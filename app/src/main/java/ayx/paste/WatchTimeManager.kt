package ayx.paste

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * AyX Paste watch-time client (adapted from ReelX). The SERVER
 * (imayx.in) is the only source of truth: this class never credits
 * time locally. Countdown is computed from the server `expires_at_ms`
 * minus a server-clock offset measured on every sync, so changing the
 * phone clock does not unlock anything.
 *
 * Product defaults for AyX Paste: first install 90 min free
 * (free_trial_minutes) and 120 min per ad (reward_minutes_per_ad).
 * These come from backend settings; the constants below are only the
 * client fallback/display defaults until the first sync. If the
 * backend still returns ReelX values (60/60), set 90/120 in the admin
 * panel (see README) - the client always follows the server.
 */
data class WatchState(
    val remainingSeconds: Long = 0,
    val expiresAtMs: Long = 0,
    val rewardMinutesPerAd: Int = WatchTimeManager.DEFAULT_REWARD_MINUTES,
    val freeTrialMinutes: Int = WatchTimeManager.DEFAULT_FREE_TRIAL_MINUTES,
    val adEnabled: Boolean = true,
    val adUnitId: String = "",
    val campaignUrl: String = "",
    val provider: String = "",
    val synced: Boolean = false,
) {
    val isLocked: Boolean get() = remainingSeconds <= 0
}

data class AdSession(
    val adSessionId: String,
    val nonce: String,
    val rewardMinutes: Int,
    val minWatchSeconds: Int,
    val adUnitId: String,
    val campaignUrl: String,
    val provider: String,
)

object WatchTimeManager {
    const val DEFAULT_FREE_TRIAL_MINUTES = 90
    const val DEFAULT_REWARD_MINUTES = 120
    private const val BASE = "https://imayx.in/api/v1"
    private lateinit var prefs: SharedPreferences

    private val _state = MutableStateFlow(WatchState())
    val state: StateFlow<WatchState> = _state

    // serverNow - deviceNow, refreshed on every successful sync.
    @Volatile private var serverOffsetMs: Long = 0
    @Volatile private var lastExpiresAtMs: Long = 0

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        prefs = EncryptedSharedPreferences.create(
            context, "ayx_paste_watch", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        lastExpiresAtMs = prefs.getLong("expires_at_ms", 0)
        serverOffsetMs = prefs.getLong("server_offset_ms", 0)
        publish()
    }

    private fun installId(): String =
        prefs.getString("install_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("install_id", it).apply()
        }

    private fun token(): String? = prefs.getString("jwt", null)

    /** Smooth local countdown tick (1s) from server expiry + offset. */
    fun tick() = publish()

    private fun publish() {
        val nowServer = System.currentTimeMillis() + serverOffsetMs
        val remaining = maxOf(0L, (lastExpiresAtMs - nowServer) / 1000)
        _state.value = _state.value.copy(
            remainingSeconds = remaining,
            expiresAtMs = lastExpiresAtMs,
        )
    }

    private fun intField(json: JSONObject, key: String, fallback: Int): Int {
        if (json.has(key)) return json.optInt(key, fallback)
        val settings = json.optJSONObject("settings")
        if (settings != null && settings.has(key)) return settings.optInt(key, fallback)
        return fallback
    }

    private fun applyStatus(json: JSONObject) {
        val serverNow = json.optLong("server_now_ms", 0)
        if (serverNow > 0) serverOffsetMs = serverNow - System.currentTimeMillis()
        lastExpiresAtMs = json.optLong("expires_at_ms", 0)
        val ad = json.optJSONObject("ad_config") ?: JSONObject()
        prefs.edit()
            .putLong("expires_at_ms", lastExpiresAtMs)
            .putLong("server_offset_ms", serverOffsetMs)
            .putString("lease_token", json.optString("lease_token"))
            .apply()
        _state.value = WatchState(
            rewardMinutesPerAd = intField(json, "reward_minutes_per_ad", DEFAULT_REWARD_MINUTES),
            freeTrialMinutes = intField(json, "free_trial_minutes", DEFAULT_FREE_TRIAL_MINUTES),
            adEnabled = ad.optBoolean("ad_enabled", true),
            adUnitId = ad.optString("ad_unit_id"),
            campaignUrl = ad.optString("campaign_url"),
            provider = ad.optString("provider"),
            synced = true,
        )
        publish()
    }

    private suspend fun request(path: String, method: String, body: JSONObject?, auth: Boolean): JSONObject =
        withContext(Dispatchers.IO) {
            val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Content-Type", "application/json")
                if (auth) token()?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
            if (body != null) {
                conn.doOutput = true
                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
            }
            val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}: $text")
            JSONObject(text)
        }

    /** Register (first launch grants the server-configured free trial). */
    suspend fun register(fcmToken: String? = null): Boolean = runCatching {
        val body = JSONObject()
            .put("install_id", installId())
            .put("app", "ayx_paste")
        if (!fcmToken.isNullOrBlank()) body.put("fcm_token", fcmToken)
        val json = request("/device/register", "POST", body, auth = false)
        prefs.edit().putString("jwt", json.optString("token")).apply()
        applyStatus(json)
        true
    }.getOrDefault(false)

    /** Poll server status. Call every 60s and onResume. */
    suspend fun sync(): Boolean {
        if (token().isNullOrBlank()) return register()
        return runCatching {
            applyStatus(request("/watch/status", "GET", null, auth = true))
            true
        }.getOrElse {
            // Token rejected/expired -> re-register same install id (trial is
            // NOT granted twice; server keys it by device hash).
            if (it.message?.contains("401") == true) register() else false
        }
    }

    suspend fun updateFcmToken(fcmToken: String) {
        if (token().isNullOrBlank()) { register(fcmToken); return }
        runCatching {
            request("/device/fcm-token", "POST", JSONObject().put("fcm_token", fcmToken), auth = true)
        }
    }

    /** Start a single-use ad session; show the ad from the returned config. */
    suspend fun startAd(): AdSession? = runCatching {
        val json = request("/ads/start", "POST", JSONObject(), auth = true)
        val ad = json.optJSONObject("ad_config") ?: JSONObject()
        AdSession(
            adSessionId = json.getString("ad_session_id"),
            nonce = json.getString("nonce"),
            rewardMinutes = json.optInt("reward_minutes", _state.value.rewardMinutesPerAd),
            minWatchSeconds = json.optInt("min_watch_seconds", 15),
            adUnitId = ad.optString("ad_unit_id"),
            campaignUrl = ad.optString("campaign_url"),
            provider = ad.optString("provider"),
        )
    }.getOrNull()

    /**
     * After the ad closes, poll status until the S2S callback credits time
     * (FCM usually lands first; this is the fallback). Returns true when
     * unlocked. Never credits locally.
     */
    suspend fun awaitUnlock(previousExpiresAtMs: Long, attempts: Int = 15): Boolean {
        repeat(attempts) {
            if (sync() && lastExpiresAtMs > previousExpiresAtMs && !_state.value.isLocked) return true
            delay(2_000)
        }
        return !_state.value.isLocked
    }

    /** "2 hr", "1 hr 30 min", "45 min" - for lock screen / buttons. */
    fun formatMinutes(minutes: Int): String = when {
        minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60} hr"
        minutes > 60 -> "${minutes / 60} hr ${minutes % 60} min"
        else -> "$minutes min"
    }

    /** Remaining pill label: "1h 29m", "29m", "Locked". */
    fun formatRemaining(seconds: Long): String = when {
        seconds <= 0 -> "Locked"
        seconds >= 3600 -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
        seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds}s"
    }
}

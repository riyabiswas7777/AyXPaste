package ayx.paste

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ApiConfig(
    val apiKey: String = "",
    val baseUrl: String = ApiSettings.GROQ_BASE,
    val model: String = ApiSettings.GROQ_MODEL,
    val provider: String = "Groq",
) {
    val hasKey: Boolean get() = apiKey.isNotBlank()
}

/**
 * The user's own API key (their cost, zero for us), stored in
 * EncryptedSharedPreferences. Default provider is Groq; any
 * OpenAI-compatible base URL + model works.
 */
object ApiSettings {
    const val GROQ_BASE = "https://api.groq.com/openai/v1"
    const val GROQ_MODEL = "llama-3.3-70b-versatile"
    const val OPENAI_BASE = "https://api.openai.com/v1"
    const val OPENAI_MODEL = "gpt-4o-mini"

    private lateinit var prefs: SharedPreferences
    private val _config = MutableStateFlow(ApiConfig())
    val config: StateFlow<ApiConfig> = _config

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        prefs = EncryptedSharedPreferences.create(
            context, "ayx_paste_api", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        _config.value = ApiConfig(
            apiKey = prefs.getString("api_key", "") ?: "",
            baseUrl = prefs.getString("base_url", GROQ_BASE) ?: GROQ_BASE,
            model = prefs.getString("model", GROQ_MODEL) ?: GROQ_MODEL,
            provider = prefs.getString("provider", "Groq") ?: "Groq",
        )
    }

    fun save(config: ApiConfig) {
        prefs.edit()
            .putString("api_key", config.apiKey.trim())
            .putString("base_url", config.baseUrl.trim().trimEnd('/'))
            .putString("model", config.model.trim())
            .putString("provider", config.provider)
            .apply()
        _config.value = config.copy(
            apiKey = config.apiKey.trim(),
            baseUrl = config.baseUrl.trim().trimEnd('/'),
            model = config.model.trim(),
        )
    }
}

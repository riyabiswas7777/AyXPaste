package ayx.paste

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * FCM receiver. On a verified ad watch the server sends a
 * watch-unlocked message; we show the notification and re-sync status
 * immediately. Poll-after-ad-close is the fallback without FCM.
 * Compiles without google-services.json; delivery needs it.
 */
class PasteMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        WatchTimeManager.init(this)
        CoroutineScope(Dispatchers.IO).launch { WatchTimeManager.updateFcmToken(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        WatchTimeManager.init(this)
        val data = message.data
        val type = data["type"].orEmpty()
        if (type.contains("watch_unlocked")) {
            val rewardMinutes = data["reward_minutes"]?.toIntOrNull()
                ?: WatchTimeManager.DEFAULT_REWARD_MINUTES
            val expiresMs = data["expires_at_ms"]?.toLongOrNull() ?: 0
            val until = if (expiresMs > 0) {
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(expiresMs))
            } else ""
            showNotification(
                title = data["title"] ?: "Watch Time Unlocked",
                body = "You watched the ad - +${WatchTimeManager.formatMinutes(rewardMinutes)} added" +
                    if (until.isNotEmpty()) " until $until." else ".",
            )
            CoroutineScope(Dispatchers.IO).launch { WatchTimeManager.sync() }
        } else {
            message.notification?.let { showNotification(it.title ?: "AyX Paste", it.body ?: "") }
        }
    }

    private fun showNotification(title: String, body: String) {
        val channelId = "ayx_paste_watch"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                channelId, "Watch time", NotificationManager.IMPORTANCE_HIGH,
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(1002, notification) }
    }
}

package de.komet.chat.llm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import de.komet.chat.MainActivity
import de.komet.chat.R
import de.komet.chat.util.Diag

/**
 * Keeps the process alive while the model is generating.
 *
 * Decoding an answer takes 20–90 seconds on the S24, and without a foreground service
 * Android is free to freeze or kill the app the moment the user switches away — the
 * answer would be gone. The service does no work itself: it holds the foreground state
 * (and with it the process) until the ViewModel stops it.
 */
class GenerationService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Antworten", NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty()
        startForegroundCompat(build(label))
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun build(label: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Komet denkt nach")
            .setContentText(
                if (label.isBlank()) "Antwort entsteht auf dem Gerät …" else "$label · Antwort entsteht …",
            )
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "generation"
        private const val NOTIFICATION_ID = 4712
        private const val EXTRA_LABEL = "label"

        fun start(context: Context, label: String) {
            val intent = Intent(context, GenerationService::class.java).putExtra(EXTRA_LABEL, label)
            runCatching { androidx.core.content.ContextCompat.startForegroundService(context, intent) }
                .onFailure { Diag.error("Dienst", "Generierung konnte nicht abgesichert werden", it) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, GenerationService::class.java)) }
        }
    }
}

package de.komet.chat.llm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps a running model download alive when the screen locks. The download itself is
 * resumable, the service is just here so Android does not freeze the app mid-transfer.
 */
class ModelDownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Modell-Downloads", NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val model = LocalModel.fromId(intent?.getStringExtra(EXTRA_MODEL))
        if (model == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat(build(model, null))

        scope.launch {
            ModelDownloader(applicationContext).download(model).collect { state ->
                DownloadBus.publish(model.id, state)
                when (state) {
                    is DownloadState.Progress -> notify(build(model, state))
                    DownloadState.Verifying -> notify(build(model, state))
                    DownloadState.Done -> {
                        notify(build(model, state))
                        stopSelf()
                    }
                    is DownloadState.Failed -> {
                        Diag.error("Download", "${model.label}: ${state.message}")
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(notification: Notification) {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun build(model: LocalModel, state: DownloadState?): Notification {
        val open = android.app.PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("${model.label} wird geladen")
            .setOngoing(state !is DownloadState.Done)
            .setSilent(true)
            .setContentIntent(open)

        when (state) {
            is DownloadState.Progress -> {
                val percent = if (state.total > 0) (state.bytes * 100 / state.total).toInt() else 0
                builder.setContentText("${humanBytes(state.bytes)} von ${humanBytes(state.total)}")
                builder.setProgress(100, percent, false)
            }
            DownloadState.Verifying -> {
                builder.setContentText("Prüfsumme wird geprüft …")
                builder.setProgress(0, 0, true)
            }
            DownloadState.Done -> builder.setContentText("Fertig – bereit zum Chatten")
            is DownloadState.Failed -> builder.setContentText(state.message)
            null -> {
                builder.setContentText("startet …")
                builder.setProgress(0, 0, true)
            }
        }
        return builder.build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "model_downloads"
        private const val NOTIFICATION_ID = 4711
        private const val EXTRA_MODEL = "model"

        fun start(context: Context, model: LocalModel) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .putExtra(EXTRA_MODEL, model.id)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ModelDownloadService::class.java))
        }
    }
}

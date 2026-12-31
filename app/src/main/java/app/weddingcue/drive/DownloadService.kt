package app.weddingcue.drive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.weddingcue.MainActivity
import app.weddingcue.R
import app.weddingcue.WeddingCueApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        val graph = (application as WeddingCueApp).graph
        scope.launch {
            graph.drive.state.collect { render(it) }
        }
        scope.launch {
            graph.settings.state.collect { render(graph.drive.state.value) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val drive = (application as WeddingCueApp).graph.drive
        if (intent?.action == ACTION_STOP) {
            drive.cancelAllDownloads()
            render(drive.state.value)
            return START_STICKY
        }
        drive.onServiceStart()
        render(drive.state.value)
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun render(snapshot: DriveUi) {
        val settings = (application as WeddingCueApp).graph.settings.snapshot()
        if (!settings.runInBackground || !busy(snapshot)) {
            if (foreground) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                foreground = false
            }
            return
        }
        startForegroundCompat(renderNotification(snapshot))
    }

    private fun startForegroundCompat(notification: Notification) {
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        foreground = true
    }

    private fun renderNotification(snapshot: DriveUi): Notification {
        val localized = localized()
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.channel_download),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.setSound(null, null)
        manager.createNotificationChannel(channel)
        val active = snapshot.jobs.firstOrNull { it.active && it.error == null }
        val waiting = snapshot.jobs.count { it.error == null }
        val text = when {
            active != null && waiting <= 1 -> localized.getString(R.string.downloading_named, active.name)
            waiting <= 1 -> localized.getString(R.string.downloading)
            else -> localized.getString(R.string.download_waiting, waiting)
        }
        val open = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            4,
            Intent(this, DownloadService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_cue)
            .setContentTitle(localized.getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, localized.getString(R.string.download_stop_all), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (active != null) {
            builder.setProgress(100, (active.progress * 100).toInt().coerceIn(0, 100), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun busy(snapshot: DriveUi): Boolean =
        snapshot.jobs.any { it.error == null }

    private fun localized(): Context {
        val language = (application as WeddingCueApp).graph.settings.snapshot().language
        if (language == "system") return this
        val config = android.content.res.Configuration(resources.configuration)
        config.setLocale(Locale.forLanguageTag(language))
        return createConfigurationContext(config)
    }

    companion object {
        private const val CHANNEL_ID = "weddingcue.download"
        private const val NOTIFICATION_ID = 42
        const val ACTION_STOP = "app.weddingcue.drive.STOP_DOWNLOADS"
    }
}

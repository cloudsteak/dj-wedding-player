package app.weddingcue.engine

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

class PlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val listener: (EngineUi) -> Unit = { render(it) }

    override fun onCreate() {
        super.onCreate()
        val graph = (application as WeddingCueApp).graph
        graph.engine.addListener(listener)
        scope.launch {
            graph.settings.state.collect { render(graph.engine.ui.value) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = (application as WeddingCueApp).graph.engine
        if (intent?.action == ACTION_PAUSE) engine.pauseAudible()
        val snapshot = engine.ui.value
        startForegroundCompat(renderNotification(snapshot))
        if (!audible(snapshot)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        (application as WeddingCueApp).graph.engine.removeListener(listener)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun render(snapshot: EngineUi) {
        if (!audible(snapshot)) {
            if (foreground) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }
        startForegroundCompat(renderNotification(snapshot))
    }

    private var foreground = false

    private fun startForegroundCompat(notification: Notification) {
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        foreground = true
    }

    private fun renderNotification(snapshot: EngineUi): Notification {
        val localized = localized()
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.channel_notification),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.setSound(null, null)
        manager.createNotificationChannel(channel)
        val title = audibleTitle(snapshot).ifBlank { localized.getString(R.string.app_name) }
        val pause = PendingIntent.getService(
            this,
            1,
            Intent(this, PlaybackService::class.java).setAction(ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_cue)
            .setContentTitle(localized.getString(R.string.app_name))
            .setContentText(title)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(android.R.drawable.ic_media_pause, localized.getString(R.string.pause), pause)
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setShowActionsInCompactView(0),
            )
            .build()
    }

    private fun audible(snapshot: EngineUi): Boolean =
        snapshot.deckA.playing || snapshot.deckB.playing || snapshot.deckA.pendingStart || snapshot.deckB.pendingStart

    private fun audibleTitle(snapshot: EngineUi): String {
        val a = snapshot.deckA
        val b = snapshot.deckB
        val aOn = a.playing || a.pendingStart
        val bOn = b.playing || b.pendingStart
        return when {
            aOn && bOn -> {
                val curve = (application as WeddingCueApp).graph.settings.snapshot().crossfaderCurve
                val aLevel = snapshot.meterA * snapshot.mixer.channelA *
                    MixMath.crossfadeGain(true, snapshot.mixer.crossfader, curve)
                val bLevel = snapshot.meterB * snapshot.mixer.channelB *
                    MixMath.crossfadeGain(false, snapshot.mixer.crossfader, curve)
                if (aLevel >= bLevel) a.title else b.title
            }
            aOn -> a.title
            bOn -> b.title
            else -> ""
        }
    }

    private fun localized(): Context {
        val language = (application as WeddingCueApp).graph.settings.snapshot().language
        if (language == "system") return this
        val config = android.content.res.Configuration(resources.configuration)
        config.setLocale(Locale.forLanguageTag(language))
        return createConfigurationContext(config)
    }

    companion object {
        private const val CHANNEL_ID = "weddingcue.playback"
        private const val NOTIFICATION_ID = 41
        private const val ACTION_PAUSE = "app.weddingcue.PAUSE"
    }
}

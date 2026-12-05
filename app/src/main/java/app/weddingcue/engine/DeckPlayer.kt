package app.weddingcue.engine

import android.content.Context
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.weddingcue.model.DeckId
import app.weddingcue.model.Waveform
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
internal class DeckPlayer(
    context: Context,
    val id: DeckId,
    private val handler: Handler,
    private val onEnded: () -> Unit,
    private val onError: () -> Unit,
) {
    var onSession: ((Int) -> Unit)? = null
    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ false,
        )
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()

    var trackId: String? = null
    var title: String = ""
    var artist: String = ""
    var storedDuration: Long = 0L
    var bpm: Float? = null
    var firstBeatMs: Long? = null
    var rms: Float = 0f
    var autoGainLinear: Float = 1f
    var waveform: Waveform? = null
    var cues: List<Long?> = List(MixMath.MAX_CUES) { null }
    var cueMs: Long = 0L
    var cuePreview: Boolean = false
    var userUnplayed: Boolean = false
    var pendingStart: Boolean = false
    var acceptEnd: Boolean = false

    private var equalizer: Equalizer? = null
    private var enhancer: LoudnessEnhancer? = null
    private var sessionId: Int = 0
    private var boostMb: Int = 0
    private var pending: Runnable? = null
    private var token: Int = 0
    private var eqHi = 0f
    private var eqMid = 0f
    private var eqLow = 0f

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && acceptEnd) {
                    acceptEnd = false
                    onEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                acceptEnd = false
                pendingStart = false
                onError()
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId != 0) onSession?.invoke(audioSessionId)
            }
        })
    }

    fun position(): Long = player.currentPosition.coerceAtLeast(0L)

    fun duration(): Long {
        val live = player.duration
        return if (live > 0) live else storedDuration.coerceAtLeast(0L)
    }

    fun remaining(): Long = (duration() - position()).coerceAtLeast(0L)

    fun cancelPending() {
        token += 1
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        pendingStart = false
    }

    fun schedule(delayMs: Long, onFire: () -> Unit) {
        cancelPending()
        if (delayMs <= 0L) {
            pendingStart = false
            onFire()
            return
        }
        pendingStart = true
        val expected = token
        val runnable = Runnable {
            if (expected == token && pendingStart) {
                pendingStart = false
                pending = null
                onFire()
            }
        }
        pending = runnable
        handler.postDelayed(runnable, delayMs)
    }

    fun attachSession(audioSessionId: Int) {
        if (audioSessionId == 0 || audioSessionId == sessionId && equalizer != null) return
        releaseFx()
        sessionId = audioSessionId
        try {
            equalizer = Equalizer(0, audioSessionId).apply { enabled = true }
            enhancer = LoudnessEnhancer(audioSessionId).apply { enabled = true }
            applyStoredEq()
            runCatching { enhancer?.setTargetGain(boostMb) }
        } catch (_: RuntimeException) {
            releaseFx()
        }
    }

    fun applyEq(hi: Float, mid: Float, low: Float) {
        eqHi = hi
        eqMid = mid
        eqLow = low
        applyStoredEq()
    }

    fun setBoost(millibels: Int) {
        boostMb = millibels.coerceIn(0, 1_000)
        runCatching { enhancer?.setTargetGain(boostMb) }
    }

    private fun applyStoredEq() {
        val eq = equalizer ?: return
        val count = eq.numberOfBands.toInt()
        if (count <= 0) return
        val bands = (0 until count).map { index ->
            val range = eq.getBandFreqRange(index.toShort())
            index.toShort() to (range[0] + range[1]) / 2
        }.sortedBy { it.second }
        val low = bands.first().first
        val high = bands.last().first
        val mids = bands.filter { it.first != low && it.first != high }.map { it.first }
            .ifEmpty { listOf(bands[bands.size / 2].first) }
        val limits = eq.bandLevelRange
        fun level(knob: Float): Short {
            val t = (knob.coerceIn(-1f, 1f) + 1f) / 2f
            return (limits[0] + (limits[1] - limits[0]) * t).roundToInt().toShort()
        }
        runCatching {
            eq.setBandLevel(low, level(eqLow))
            mids.forEach { eq.setBandLevel(it, level(eqMid)) }
            if (high != low) eq.setBandLevel(high, level(eqHi))
        }
    }

    private fun releaseFx() {
        runCatching { equalizer?.release() }
        runCatching { enhancer?.release() }
        equalizer = null
        enhancer = null
    }
}

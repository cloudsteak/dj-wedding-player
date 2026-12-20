package app.weddingcue.engine

import android.content.Context
import android.media.audiofx.LoudnessEnhancer
import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.common.audio.AudioProcessor
import app.weddingcue.model.DeckId
import app.weddingcue.model.Waveform

@OptIn(UnstableApi::class)
internal class DeckPlayer(
    context: Context,
    val id: DeckId,
    private val handler: Handler,
    private val onEnded: () -> Unit,
    private val onError: () -> Unit,
    audioTrackTempo: Boolean = true,
) {
    var onSession: ((Int) -> Unit)? = null
    var onPlayingChanged: (() -> Unit)? = null
    private val tone = DeckEqualizer()

    /**
     * VBR MP3 has no sample timestamps. Without an index, a seek lands tens or
     * hundreds of milliseconds away from the requested beat, so the grids never meet.
     */
    private val extractors = DefaultExtractorsFactory()
        .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(context, extractors))
        .setRenderersFactory(object : DefaultRenderersFactory(context) {
            init {
                setEnableAudioTrackPlaybackParams(audioTrackTempo)
            }
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf<AudioProcessor>(tone))
                    .build()
            }
        })
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ false,
        )
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBackBuffer(3_000, true)
                .build(),
        )
        .build()
        .also { it.setSeekParameters(SeekParameters.EXACT) }

    var trackId: String? = null
    var title: String = ""
    var artist: String = ""
    var storedDuration: Long = 0L
    var bpm: Float? = null
    var firstBeatMs: Long? = null
    var tempo = DeckTempo()
    var anchor = PositionAnchor(0.0, 0L, 1.0, false)
    var faderWaiting = false
    private var bendFactor = 1.0
    private var bendUntilMs = 0L
    private var lastTempoApplyMs = 0L
    private var pendingRate: Double? = null
    private var nudgeUntilMs = 0L
    var baseRate = 1.0
    var lastSlipAt = 0L
    var slipCollect = 0
    val slipSample = DoubleArray(3)
    var phaseOffsetMs = 0.0
    var rateSampleAt = 0L
    var rateSamplePos = 0L
    var rateWaitFrom = 0L
    var downbeatBeatIndex: Int = 0
    var downbeatConfident: Boolean = true
    var tempoStable: Boolean = true
    var gridLocked: Boolean = false
    /** True only while a stable grid is allowed to stay in sync lock. */
    var syncLockHeld: Boolean = false
    var rms: Float = 0f
    var autoGainLinear: Float = 1f
    var waveform: Waveform? = null
    var cues: List<Long?> = List(MixMath.MAX_CUES) { null }
    var cueMs: Long = 0L
    var cuePreview: Boolean = false
    var cueHoldArmed: Boolean = false
    var userUnplayed: Boolean = false
    var pendingStart: Boolean = false
    var acceptEnd: Boolean = false
    var mediaReady: Boolean = false

    /** Bumped to drop a sync that is still waiting to start. */
    var phaseToken: Int = 0

    private var enhancer: LoudnessEnhancer? = null
    private var sessionId: Int = 0
    private var boostMb: Int = 0
    private var pending: Runnable? = null
    private var token: Int = 0
    private var seekMark = 0L
    private var seekSerial = 0
    private var seekFollowSerial = 0
    private var seekFollowUp: ((Long) -> Unit)? = null

    companion object {
        private var clocksLogged = false
    }

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> mediaReady = true
                    Player.STATE_IDLE -> mediaReady = false
                    Player.STATE_ENDED -> {
                        if (acceptEnd) {
                            acceptEnd = false
                            pendingStart = false
                            onEnded()
                        }
                    }
                }
                if (
                    playbackState == Player.STATE_READY ||
                    playbackState == Player.STATE_ENDED ||
                    playbackState == Player.STATE_BUFFERING
                ) {
                    handler.post { onPlayingChanged?.invoke() }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) pendingStart = false
                handler.post { onPlayingChanged?.invoke() }
            }

            override fun onPlayerError(error: PlaybackException) {
                acceptEnd = false
                pendingStart = false
                mediaReady = false
                onError()
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId != 0) handler.post { onSession?.invoke(audioSessionId) }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK) return
                val follow = seekFollowUp ?: return
                val serial = seekFollowSerial
                seekFollowUp = null
                val took = (SystemClock.elapsedRealtime() - seekMark).coerceIn(0L, 250L)
                handler.post {
                    if (serial != seekSerial) return@post
                    follow(took)
                }
            }
        })
    }

    /**
     * Seek, then report how long the jump took. The other deck keeps playing
     * during that time, so a beat-aligned seek lands late without this.
     */
    fun seekTo(positionMs: Long, onApplied: ((tookMs: Long) -> Unit)? = null) {
        seekSerial += 1
        seekFollowSerial = seekSerial
        seekMark = SystemClock.elapsedRealtime()
        seekFollowUp = onApplied
        player.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun position(): Long = player.currentPosition.coerceAtLeast(0L)

    fun audioSessionId(): Int = player.audioSessionId

    fun duration(): Long {
        val live = player.duration
        // Only trust ExoPlayer after READY. During BUFFERING it can still report
        // the previous track's length, which breaks autoplay overlap timing.
        return if (mediaReady && live > 0L) live else storedDuration.coerceAtLeast(0L)
    }

    fun remaining(): Long {
        val length = duration()
        if (length <= 0L) return Long.MAX_VALUE
        return (length - position()).coerceAtLeast(0L)
    }

    fun applyTempo() {
        val speed = (tempo.rate * bendFactor).toFloat().coerceIn(0.1f, 8f)
        val pitch = if (tempo.masterTempo) 1f else speed
        player.playbackParameters = PlaybackParameters(speed, pitch)
        captureAnchor()
    }

    fun setRate(rate: Double, nowMs: Long = SystemClock.elapsedRealtime()) {
        val next = TempoMath.clamp(rate, tempo.range)
        if (kotlin.math.abs(next - tempo.rate) < 0.0001) return
        pendingRate = next
        if (TempoMath.shouldApply(lastTempoApplyMs, nowMs, tempo.rate, next)) {
            commitRate(nowMs)
        } else {
            handler.postDelayed({ commitRate(SystemClock.elapsedRealtime()) }, 100L)
        }
    }

    private fun commitRate(nowMs: Long) {
        val next = pendingRate ?: return
        pendingRate = null
        if (kotlin.math.abs(next - tempo.rate) < 0.0001) return
        if (!TempoMath.shouldApply(lastTempoApplyMs, nowMs, tempo.rate, next) && lastTempoApplyMs != 0L) {
            pendingRate = next
            handler.postDelayed({ commitRate(SystemClock.elapsedRealtime()) }, 100L)
            return
        }
        tempo = tempo.copy(rate = next)
        lastTempoApplyMs = nowMs
        applyTempo()
    }

    fun bendForJog(steps: Int) {
        if (steps == 0) return
        bendFactor = if (steps > 0) 1.04 else 0.96
        bendUntilMs = SystemClock.elapsedRealtime() + 150L
        applyTempo()
        handler.postDelayed({
            if (SystemClock.elapsedRealtime() >= bendUntilMs) {
                bendFactor = 1.0
                applyTempo()
            }
        }, 150L)
    }

    fun nudge(factor: Double) {
        baseRate = tempo.rate
        nudgeUntilMs = SystemClock.elapsedRealtime() + 2_000L
        tempo = tempo.copy(rate = TempoMath.clamp(baseRate * (1.0 + factor), tempo.range))
        applyTempo()
        handler.postDelayed({
            if (SystemClock.elapsedRealtime() >= nudgeUntilMs && tempo.syncLocked) {
                tempo = tempo.copy(rate = baseRate)
                applyTempo()
            }
        }, 2_000L)
    }

    fun nudging(): Boolean = SystemClock.elapsedRealtime() < nudgeUntilMs

    fun endNudge() {
        nudgeUntilMs = 0L
    }

    fun captureAnchor() {
        val frame = System.nanoTime()
        if (!clocksLogged) {
            clocksLogged = true
            android.util.Log.i(
                "WaveformClock",
                "nanoTime-elapsedRealtimeNanos=${frame - SystemClock.elapsedRealtimeNanos()}",
            )
        }
        anchor = PositionAnchor(
            positionMs = position().toDouble(),
            atNanos = frame,
            rate = tempo.rate * bendFactor,
            playing = player.isPlaying,
        )
    }

    fun resetMedia() {
        phaseToken += 1
        bendFactor = 1.0
        applyTempo()
        cancelPending()
        acceptEnd = false
        mediaReady = false
        cuePreview = false
        player.stop()
        player.clearMediaItems()
        player.playWhenReady = false
    }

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
        if (audioSessionId == 0) return
        if (audioSessionId == sessionId && enhancer != null) return
        runCatching { enhancer?.release() }
        enhancer = null
        sessionId = audioSessionId
        try {
            enhancer = LoudnessEnhancer(audioSessionId).apply {
                enabled = true
                setTargetGain(boostMb)
            }
        } catch (_: RuntimeException) {
            runCatching { enhancer?.release() }
            enhancer = null
            sessionId = 0
        }
    }

    fun applyEq(hi: Float, mid: Float, low: Float) {
        tone.setBands(hi, mid, low)
    }

    fun setIsolator(enabled: Boolean) {
        tone.setIsolator(enabled)
    }

    fun setBoost(millibels: Int) {
        boostMb = millibels.coerceIn(0, 1_000)
        runCatching { enhancer?.setTargetGain(boostMb) }
    }
}

package app.weddingcue.engine

import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import app.weddingcue.model.DeckId
import app.weddingcue.model.Waveform
import java.util.concurrent.Executors
import kotlin.math.ln
import kotlin.math.max

/**
 * One deck of the native DJ engine. The methods named like the old player
 * keep [AudioEngine] on the same play, pause, seek and volume calls.
 */
internal class DeckPlayer(
    private val host: NativeEngineHost,
    val id: DeckId,
    private val handler: Handler,
    private val onEnded: () -> Unit,
    private val onError: () -> Unit,
) {
    var onPlayingChanged: (() -> Unit)? = null
    var onLoaded: (() -> Unit)? = null
    private val index = if (id == DeckId.A) 0 else 1
    private val engine get() = host.engine

    val player = PlayerApi()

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
    var peak: Float? = null
    var autoGainLinear: Float = 1f
    var peakCapped: Boolean = false
    /** Auto gain is chosen once for this load and then left alone while the song plays. */
    var autoGainSettled: Boolean = false
    /** Library RMS for this load has been applied. Native peak may still be pending. */
    var libraryGainReady: Boolean = false
    var playWhenGainReady: Boolean = false
    var playWhenGainReadyManual: Boolean = false
    var waveform: Waveform? = null
    var cues: List<Long?> = List(MixMath.MAX_CUES) { null }
    var cueMs: Long = 0L
    var cuePreview: Boolean = false
    var cueHoldArmed: Boolean = false
    var userUnplayed: Boolean = false
    var pendingStart: Boolean = false
    var acceptEnd: Boolean = false
    var mediaReady: Boolean = false
    var ended: Boolean = false
        private set
    var pendingLoad: PendingLoad? = null

    data class PendingLoad(
        val trackId: String,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val byUser: Boolean,
        val autoStart: Boolean,
    )

    /** Bumped to drop a sync that is still waiting to start. */
    var phaseToken: Int = 0

    private var isolator = false
    private var eqHi = 0f
    private var eqMid = 0f
    private var eqLow = 0f
    private var wantPlay = false
    private var pending: Runnable? = null
    private var token: Int = 0
    private var seekMark = 0L
    private var seekSerial = 0
    private var seekFollowSerial = 0
    private var seekFollowUp: ((Long) -> Unit)? = null
    private var endWatch: Runnable? = null

    private val loads = DeckLoadSession(
        deck = index,
        port = host,
        executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "deck-load-$index").apply { isDaemon = true }
        },
        postToMain = { runnable -> handler.post(runnable) },
    )

    companion object {
        private var clocksLogged = false
    }

    inner class PlayerApi {
        val isPlaying: Boolean
            get() = mediaReady && engine.playing(index)

        var playWhenReady: Boolean
            get() = wantPlay
            set(value) {
                wantPlay = value
                if (value) play() else pause()
            }

        var volume: Float = 1f
            set(value) {
                field = value.coerceAtLeast(0f)
                engine.setGain(index, field)
            }

        val playbackParameters = PlaybackSpeed()

        fun play() {
            wantPlay = true
            ended = false
            if (!mediaReady) {
                pendingStart = true
                return
            }
            engine.play(index, true)
            pendingStart = false
            watchEnd()
            handler.post { onPlayingChanged?.invoke() }
        }

        fun pause() {
            wantPlay = false
            engine.play(index, false)
            stopEndWatch()
            handler.post { onPlayingChanged?.invoke() }
        }

        fun seekTo(positionMs: Long) {
            seekTo(positionMs, null)
        }

        fun clearMediaItems() {
            unload()
        }

        fun release() {
            unload()
        }
    }

    inner class PlaybackSpeed {
        val speed: Float
            get() = (tempo.rate * bendFactor).toFloat()
    }

    /**
     * Load [uri] on this deck. Requests are serialized per deck; a newer load
     * or unload supersedes a queued older one.
     *
     * If the native load fails, [onError] is called once. [mediaReady] then
     * matches [DjEngine.loaded]: analysis can fail before the deck is touched,
     * so a previous track may still be loaded; a later failure leaves the deck
     * empty.
     */
    fun prepare(uri: Uri) {
        ended = false
        loads.requestLoad(
            openAndLoad = { host.load(index, uri) },
            onSuccess = {
                mediaReady = true
                ended = false
                applyTempo()
                applyEq(eqHi, eqMid, eqLow)
                engine.seek(index, 0.0)
                wantPlay = false
                engine.play(index, false)
                onLoaded?.invoke()
                onPlayingChanged?.invoke()
            },
            onFailure = { engineLoaded ->
                Log.e("WeddingCueEngine", "load deck $index failed")
                mediaReady = engineLoaded
                if (!engineLoaded) {
                    wantPlay = false
                    pendingStart = false
                    acceptEnd = false
                }
                onError()
            },
        )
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
        ended = false
        if (mediaReady) {
            engine.seek(index, positionMs.coerceAtLeast(0L) / 1000.0)
        }
        val follow = seekFollowUp ?: return
        val serial = seekFollowSerial
        seekFollowUp = null
        val took = (SystemClock.elapsedRealtime() - seekMark).coerceIn(0L, 250L)
        handler.post {
            if (serial != seekSerial) return@post
            follow(took)
        }
    }

    fun position(): Long {
        if (!mediaReady) return 0L
        return (engine.position(index) * 1000.0).toLong().coerceAtLeast(0L)
    }

    fun sourceLost(): Boolean = mediaReady && engine.sourceLost(index)

    fun sourceLostReason(): Int = if (mediaReady) engine.sourceLostReason(index) else 0

    fun duration(): Long {
        val live = if (mediaReady) (engine.duration(index) * 1000.0).toLong() else 0L
        return if (mediaReady && live > 0L) live else storedDuration.coerceAtLeast(0L)
    }

    fun remaining(): Long {
        val length = duration()
        if (length <= 0L) return Long.MAX_VALUE
        return (length - position()).coerceAtLeast(0L)
    }

    fun applyTempo() {
        val speed = (tempo.rate * bendFactor).toFloat().coerceIn(0.1f, 8f)
        engine.setRate(index, speed)
        engine.setKeylock(index, tempo.masterTempo)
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
        if (player.isPlaying) watchEnd()
    }

    fun resetMedia() {
        phaseToken += 1
        bendFactor = 1.0
        applyTempo()
        cancelPending()
        acceptEnd = false
        mediaReady = false
        ended = false
        cuePreview = false
        wantPlay = false
        libraryGainReady = false
        unload()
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

    fun applyEq(hi: Float, mid: Float, low: Float) {
        eqHi = hi
        eqMid = mid
        eqLow = low
        engine.setEq(index, bandDb(low), bandDb(mid), bandDb(hi))
    }

    fun setIsolator(enabled: Boolean) {
        isolator = enabled
        applyEq(eqHi, eqMid, eqLow)
    }

    fun setOutputGain(linear: Float) {
        player.volume = linear
    }

    /** Trim gain. May sit above unity so a quiet song can be brought up. */
    fun setTrimGain(linear: Float) {
        engine.setGain(index, linear.coerceAtLeast(0f))
    }

    /** Whole-track native load-time sample peak, linear. Null if the deck is empty or silent. */
    fun nativePeakLinear(): Float? {
        if (!mediaReady) return null
        val loudnessDb = FloatArray(1)
        val peakDb = FloatArray(1)
        engine.getLevel(index, loudnessDb, peakDb)
        return MixMath.peakFromDb(peakDb[0])
    }

    /** Channel fader, crossfader and master, kept off the trim so the meter stays pre-fader. */
    fun setStageGain(linear: Float) {
        engine.setFader(index, linear.coerceIn(0f, 1f))
    }

    fun liveRms(): Float = engine.getMeter(index)

    private fun bandDb(knob: Float): Float {
        if (!isolator) return EqCurve.db(knob)
        val gain = EqCurve.isolatorGain(knob)
        if (gain <= 0.0001f) return -12f
        return (20.0 * ln(gain.toDouble()) / ln(10.0)).toFloat()
    }

    private fun unload() {
        stopEndWatch()
        engine.play(index, false)
        mediaReady = false
        loads.requestUnload()
    }

    private fun watchEnd() {
        if (endWatch != null) return
        val watch = object : Runnable {
            override fun run() {
                if (!wantPlay && !player.isPlaying) {
                    endWatch = null
                    return
                }
                val length = duration()
                val atEnd = mediaReady && !engine.playing(index) && length > 0L &&
                    position() >= max(0L, length - 40L)
                if (atEnd) {
                    endWatch = null
                    wantPlay = false
                    ended = true
                    pendingStart = false
                    if (acceptEnd) {
                        acceptEnd = false
                        onEnded()
                    }
                    onPlayingChanged?.invoke()
                    return
                }
                handler.postDelayed(this, 50L)
            }
        }
        endWatch = watch
        handler.postDelayed(watch, 50L)
    }

    private fun stopEndWatch() {
        endWatch?.let { handler.removeCallbacks(it) }
        endWatch = null
    }
}

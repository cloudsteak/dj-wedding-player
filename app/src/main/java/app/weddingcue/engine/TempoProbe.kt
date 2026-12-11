@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package app.weddingcue.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import app.weddingcue.model.DeckId
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/**
 * Tablet measurements for T-TEMPO-2, T-TEMPO-3 and T-TEMPO-5.
 * Each run logs under its own tag and can be started from a debug build or an instrumented test.
 * The players are separate from the decks on screen.
 */
@UnstableApi
object TempoProbe {
    val status = MutableStateFlow("idle")

    @Volatile
    private var running = false

    enum class Job(val label: String) {
        TEMPO2_SONIC("TEMPO2 sonic"),
        TEMPO2_AUDIO_TRACK("TEMPO2 audiotrack"),
        TEMPO3_VINYL("TEMPO3 vinyl"),
        TEMPO3_MASTER("TEMPO3 mt"),
        TEMPO5("TEMPO5"),
    }

    fun launch(context: Context, job: Job) {
        if (running) return
        running = true
        val appContext = context.applicationContext
        Thread {
            try {
                status.value = job.label
                when (job) {
                    Job.TEMPO2_SONIC -> measureTempo2(appContext, audioTrack = false)
                    Job.TEMPO2_AUDIO_TRACK -> measureTempo2(appContext, audioTrack = true)
                    Job.TEMPO3_VINYL -> measureTempo3(appContext, masterTempo = false)
                    Job.TEMPO3_MASTER -> measureTempo3(appContext, masterTempo = true)
                    Job.TEMPO5 -> measureTempo5(appContext)
                }
                status.value = "done ${job.label}"
            } catch (error: Throwable) {
                Log.e(job.name, job.label, error)
                status.value = "failed ${job.label}: ${error.message}"
            } finally {
                running = false
            }
        }.apply {
            name = "tempo-probe"
            start()
        }
    }

    /**
     * Twenty steps from rate 1.00 to 1.05.
     * Reaction time starts at [DeckPlayer.applyTempo] and ends when a 100 ms
     * window of currentPosition is within 0.5% of the target. currentPosition
     * is whole milliseconds, so the band is at least 1 ms / window.
     */
    fun measureTempo2(context: Context, audioTrack: Boolean): Tempo2Result {
        val path = if (audioTrack) "audiotrack" else "sonic"
        val file = toneFile(context, "tempo2-$path.wav", 180_000L)
        val deck = open(context, file, DeckId.A, audioTrack, masterTempo = false, rate = 1.0)
        try {
            awaitMoving(deck)
            checkBaseline(deck, path)
            val samples = DoubleArray(REPEATS)
            for (index in samples.indices) {
                onMain {
                    deck.tempo = deck.tempo.copy(rate = 1.0, masterTempo = false)
                    deck.applyTempo()
                }
                waitUntilRate(deck, 1.0, System.nanoTime(), 1_500L, path)
                val started = onMain {
                    deck.tempo = deck.tempo.copy(rate = TARGET_RATE, masterTempo = false)
                    deck.applyTempo()
                    System.nanoTime()
                }
                val reaction = waitUntilRate(deck, TARGET_RATE, started, 2_000L, path)
                samples[index] = reaction
                report(TAG2, "path=$path repeat=${index + 1} reactionMs=${format(reaction)}")
            }
            val result = Tempo2Result(path, median(samples), percentile(samples, 0.95), samples.toList())
            report(
                TAG2,
                "path=$path medianMs=${format(result.medianMs)} p95Ms=${format(result.p95Ms)} " +
                    "band=max(0.5% of target, 1 ms/window)",
            )
            return result
        } finally {
            release(deck)
            file.delete()
        }
    }

    /**
     * Ten minutes at rate 128/124. The logged error is
     * (currentPosition - start) / (elapsed nanoTime in ms * rate) - 1.
     */
    fun measureTempo3(context: Context, masterTempo: Boolean, minutes: Int = 10): Tempo3Result {
        val mode = if (masterTempo) "mt" else "vinyl"
        val rate = 128.0 / 124.0
        val file = toneFile(context, "tempo3-$mode.wav", minutes * 60_000L + 20_000L)
        val deck = open(context, file, DeckId.A, audioTrack = false, masterTempo = masterTempo, rate = rate)
        try {
            awaitMoving(deck)
            val start = onMain { System.nanoTime() to deck.position().toDouble() }
            val startNanos = start.first
            val startPos = start.second
            val errors = ArrayList<Double>(minutes)
            for (minute in 1..minutes) {
                sleepUntil(startNanos, minute * 60_000L)
                val sample = onMain { System.nanoTime() to deck.position().toDouble() }
                val error = clockError(sample.second, startPos, startNanos, rate, sample.first)
                errors += error
                report(TAG3, "path=sonic mode=$mode minute=$minute error=${format(error)}")
            }
            val result = Tempo3Result(mode, errors.last(), errors)
            report(TAG3, "path=sonic mode=$mode endError=${format(result.endError)} minutes=$minutes")
            return result
        } finally {
            release(deck)
            file.delete()
        }
    }

    /**
     * Two decks, 120 against 126, held by the same lock step the engine uses.
     * Phase error is logged every second. Loopback recording is not part of this run.
     */
    fun measureTempo5(context: Context, minutes: Int = 10): Tempo5Result {
        val file = toneFile(context, "tempo5.wav", minutes * 60_000L + 30_000L)
        val leader = open(context, file, DeckId.A, audioTrack = false, masterTempo = false, rate = 1.0)
        val follower = open(
            context,
            file,
            DeckId.B,
            audioTrack = false,
            masterTempo = false,
            rate = TempoMath.matchRate(120.0, 1.0, 126.0),
        )
        try {
            onMain {
                leader.bpm = 120f
                leader.firstBeatMs = 0L
                follower.bpm = 126f
                follower.firstBeatMs = 0L
                follower.baseRate = follower.tempo.rate
                follower.tempo = follower.tempo.copy(syncLocked = true)
            }
            awaitMoving(leader)
            awaitMoving(follower)
            onMain { follower.seekTo(aligned(follower, leader)) }
            Thread.sleep(400)
            val started = System.nanoTime()
            var lastSlipAt = 0L
            var lastLoggedSecond = -1
            val samples = ArrayList<Pair<Double, Double>>()
            while (elapsedMs(started) < minutes * 60_000L) {
                val now = SystemClock.elapsedRealtime()
                if (!follower.nudging() && now - lastSlipAt >= 500L) {
                    lastSlipAt = now
                    val slip = slipMs(follower, leader)
                    onMain {
                        when (val move = TempoMath.lockMove(slip, follower.tempo.masterTempo)) {
                            LockMove.Hold -> Unit
                            LockMove.Seek -> follower.seekTo(aligned(follower, leader))
                            is LockMove.Nudge -> follower.nudge(move.factor)
                        }
                    }
                }
                val second = (elapsedMs(started) / 1000L).toInt()
                if (second != lastLoggedSecond) {
                    lastLoggedSecond = second
                    val slip = slipMs(follower, leader)
                    val minute = elapsedMs(started) / 60_000.0
                    samples += minute to slip
                    report(TAG5, "tSec=$second slipMs=${format(slip)}")
                }
                Thread.sleep(50)
            }
            val scored = samples.filter { it.first * 60_000.0 >= 2_000.0 }
            val slips = scored.map { it.second }
            val result = Tempo5Result(
                medianMs = median(slips.toDoubleArray()),
                maxAbsMs = slips.maxOfOrNull { abs(it) } ?: 0.0,
                trendMsPerMin = trend(scored),
            )
            report(
                TAG5,
                "medianMs=${format(result.medianMs)} maxAbsMs=${format(result.maxAbsMs)} " +
                    "trendMsPerMin=${format(result.trendMsPerMin)} scoredFromSec=2",
            )
            return result
        } finally {
            release(follower)
            release(leader)
            file.delete()
        }
    }

    private fun open(
        context: Context,
        file: File,
        id: DeckId,
        audioTrack: Boolean,
        masterTempo: Boolean,
        rate: Double,
    ): DeckPlayer {
        return onMain {
            val deck = DeckPlayer(
                context.applicationContext,
                id,
                Handler(Looper.getMainLooper()),
                onEnded = {},
                onError = {},
                audioTrackTempo = audioTrack,
            )
            deck.storedDuration = 60L * 60L * 1000L
            deck.tempo = DeckTempo(rate = rate, range = TempoRange.R16, masterTempo = masterTempo)
            deck.player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            deck.player.prepare()
            deck.player.play()
            deck.applyTempo()
            deck
        }
    }

    private fun awaitMoving(deck: DeckPlayer) {
        val deadline = SystemClock.elapsedRealtime() + 8_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            val started = onMain { deck.player.isPlaying && deck.position() > 100L }
            if (started) return
            Thread.sleep(20)
        }
        error("playback did not start")
    }

    /**
     * Two seconds at rate 1.00. A clock that is already outside 2% cannot time the later steps.
     */
    private fun checkBaseline(deck: DeckPlayer, path: String) {
        onMain {
            deck.tempo = deck.tempo.copy(rate = 1.0, masterTempo = false)
            deck.applyTempo()
        }
        val start = onMain { System.nanoTime() to deck.position() }
        Thread.sleep(2_000)
        val end = onMain { System.nanoTime() to deck.position() }
        val elapsedMs = (end.first - start.first) / 1_000_000.0
        val raw = if (elapsedMs <= 0.0) 0.0 else (end.second - start.second) / elapsedMs
        report(
            TAG2,
            "path=$path baseline elapsedMs=${format(elapsedMs)} raw=${format(raw)} target=1.00 band=0.02",
        )
        if (abs(raw - 1.0) > 0.02) {
            error("mérés érvénytelen: path=$path raw=${format(raw)} target=1.00 band=0.02")
        }
    }

    private fun waitUntilRate(
        deck: DeckPlayer,
        target: Double,
        startedNanos: Long,
        timeoutMs: Long,
        path: String,
    ): Double {
        val history = ArrayDeque<Pair<Long, Long>>()
        val windows = ArrayList<String>()
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        var lastWindowAt = 0L
        var polls = 0
        var lastSpanMs = 0.0
        while (System.nanoTime() < deadline) {
            polls++
            val sample = onMain { System.nanoTime() to deck.position() }
            val now = sample.first
            val position = sample.second
            history.addLast(now to position)
            // Drop the oldest sample only once the one after it is already 100 ms old,
            // so the kept window does not collapse under the 100 ms gate.
            while (history.size > 2 && now - history.elementAt(1).first >= 100_000_000L) history.removeFirst()
            val spanMs = (now - history.first().first) / 1_000_000.0
            lastSpanMs = spanMs
            if (spanMs >= 100.0 && (lastWindowAt == 0L || now - lastWindowAt >= 100_000_000L)) {
                lastWindowAt = now
                val observed = (position - history.first().second) / spanMs
                val band = max(0.005 * target, 1.0 / spanMs)
                val line = "raw=${format(observed)} target=${format(target)} band=${format(band)}"
                windows += line
                report(TAG2, "path=$path $line")
                if (abs(observed - target) <= band) {
                    report(TAG2, "path=$path windows=${windows.size}")
                    return (now - startedNanos) / 1_000_000.0
                }
            }
            Thread.sleep(20)
        }
        report(
            TAG2,
            "path=$path windows=${windows.size} polls=$polls lastSpanMs=${format(lastSpanMs)} target=${format(target)}",
        )
        return timeoutMs.toDouble()
    }

    private fun clockError(
        position: Double,
        startPos: Double,
        startNanos: Long,
        rate: Double,
        nowNanos: Long = System.nanoTime(),
    ): Double {
        val elapsedMs = (nowNanos - startNanos) / 1_000_000.0
        return (position - startPos) / (elapsedMs * rate) - 1.0
    }

    private fun slipMs(follower: DeckPlayer, leader: DeckPlayer): Double = onMain {
        val media = SyncMath.phaseSlipMs(
            thisPositionMs = follower.position(),
            thisFirstBeatMs = follower.firstBeatMs ?: 0L,
            thisBpm = follower.bpm ?: 126f,
            otherPositionMs = leader.position(),
            otherFirstBeatMs = leader.firstBeatMs ?: 0L,
            otherBpm = leader.bpm ?: 120f,
            thisDurationMs = follower.duration(),
        )
        TempoMath.heardSlipMs(media, follower.tempo.rate)
    }

    private fun aligned(follower: DeckPlayer, leader: DeckPlayer): Long = onMain {
        SyncMath.alignedPositionMs(
            thisPositionMs = follower.position(),
            thisFirstBeatMs = follower.firstBeatMs ?: 0L,
            thisBpm = follower.bpm ?: 126f,
            otherPositionMs = leader.position(),
            otherFirstBeatMs = leader.firstBeatMs ?: 0L,
            otherBpm = leader.bpm ?: 120f,
            thisDurationMs = follower.duration(),
        )
    }

    private fun toneFile(context: Context, name: String, durationMs: Long): File {
        val file = File(context.cacheDir, name)
        writeTone(file, durationMs)
        return file
    }

    private fun writeTone(file: File, durationMs: Long) {
        val sampleRate = 44_100
        val frames = durationMs * sampleRate / 1000L
        val dataBytes = frames * 2L
        FileOutputStream(file).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt((36L + dataBytes).toInt())
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)
            header.putShort(1)
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataBytes.toInt())
            out.write(header.array())
            val buffer = ByteBuffer.allocate(8_192).order(ByteOrder.LITTLE_ENDIAN)
            var index = 0L
            while (index < frames) {
                val sample = (sin(2.0 * Math.PI * 440.0 * index / sampleRate) * 0.2 * 32_767.0).toInt()
                buffer.putShort(sample.toShort())
                index++
                if (buffer.position() == buffer.capacity() || index == frames) {
                    out.write(buffer.array(), 0, buffer.position())
                    buffer.clear()
                }
            }
        }
    }

    private fun release(deck: DeckPlayer) {
        onMain {
            deck.player.release()
        }
    }

    private fun sleepUntil(startNanos: Long, atMs: Long) {
        val remaining = atMs - elapsedMs(startNanos)
        if (remaining > 0) Thread.sleep(remaining)
    }

    private fun elapsedMs(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000L

    /**
     * The probe players are created on the main looper, and DeckPlayer posts its
     * delayed tempo callbacks there too. The measurement thread only waits.
     */
    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val value = AtomicReference<T>()
        val failure = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                value.set(block())
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                latch.countDown()
            }
        }
        check(latch.await(30, TimeUnit.SECONDS)) { "player call on the main looper timed out" }
        failure.get()?.let { throw it }
        return value.get()
    }

    /** Logcat plus stdout, so a long run keeps producing instrumentation output. */
    private fun report(tag: String, message: String) {
        Log.i(tag, message)
        println("$tag $message")
    }

    private fun median(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2.0 else sorted[mid]
    }

    private fun percentile(values: DoubleArray, fraction: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val index = ((sorted.size - 1) * fraction).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }

    private fun trend(samples: List<Pair<Double, Double>>): Double {
        if (samples.size < 2) return 0.0
        val meanX = samples.sumOf { it.first } / samples.size
        val meanY = samples.sumOf { it.second } / samples.size
        var numerator = 0.0
        var denominator = 0.0
        for ((minute, slip) in samples) {
            numerator += (minute - meanX) * (slip - meanY)
            denominator += (minute - meanX) * (minute - meanX)
        }
        return if (denominator == 0.0) 0.0 else numerator / denominator
    }

    private fun format(value: Double): String = String.format(java.util.Locale.US, "%.6g", value)

    private const val REPEATS = 20
    private const val TARGET_RATE = 1.05
    const val TAG2 = "TEMPO2"
    const val TAG3 = "TEMPO3"
    const val TAG5 = "TEMPO5"
}

data class Tempo2Result(val path: String, val medianMs: Double, val p95Ms: Double, val samplesMs: List<Double>)

data class Tempo3Result(val mode: String, val endError: Double, val errors: List<Double>)

data class Tempo5Result(val medianMs: Double, val maxAbsMs: Double, val trendMsPerMin: Double)

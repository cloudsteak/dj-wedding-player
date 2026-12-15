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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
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
        TEMPO3_VINYL("TEMPO3 vinyl sonic"),
        TEMPO3_MASTER("TEMPO3 mt sonic"),
        TEMPO3_VINYL_AUDIO_TRACK("TEMPO3 vinyl audiotrack"),
        TEMPO3_MASTER_AUDIO_TRACK("TEMPO3 mt audiotrack"),
        TEMPO5("TEMPO5 audiotrack"),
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
                    Job.TEMPO3_VINYL -> measureTempo3(appContext, masterTempo = false, audioTrack = false)
                    Job.TEMPO3_MASTER -> measureTempo3(appContext, masterTempo = true, audioTrack = false)
                    Job.TEMPO3_VINYL_AUDIO_TRACK -> measureTempo3(appContext, masterTempo = false, audioTrack = true)
                    Job.TEMPO3_MASTER_AUDIO_TRACK -> measureTempo3(appContext, masterTempo = true, audioTrack = true)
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
     * One second before applyTempo and three seconds after, sampled every 10 ms.
     * The reaction time is the breakpoint whose two fixed-slope lines fit best.
     */
    fun measureTempo2(context: Context, audioTrack: Boolean): Tempo2Result {
        val path = if (audioTrack) "audiotrack" else "sonic"
        val file = toneFile(context, "tempo2-$path.wav", 180_000L)
        val deck = open(context, file, DeckId.A, audioTrack, masterTempo = false, rate = 1.0)
        try {
            awaitMoving(deck)
            val reactions = ArrayList<Double>(REPEATS)
            for (index in 0 until REPEATS) {
                onMain {
                    deck.tempo = deck.tempo.copy(rate = 1.0, masterTempo = false)
                    deck.applyTempo()
                }
                Thread.sleep(1_000)
                val before = sampleClock(deck, 1_000L)
                val t0 = onMain {
                    deck.tempo = deck.tempo.copy(rate = TARGET_RATE, masterTempo = false)
                    val started = System.nanoTime()
                    deck.applyTempo()
                    started
                }
                val after = sampleClock(deck, 3_000L)
                val fit = fitStep(before, after, t0)
                if (fit.valid) reactions += fit.reactionMs
                report(
                    TAG2,
                    "path=$path repeat=${index + 1} reactionMs=${format(fit.reactionMs)} " +
                        "slopeBefore=${format(fit.slopeBefore)} slopeAfter=${format(fit.slopeAfter)} " +
                        "valid=${fit.valid}",
                )
            }
            val values = reactions.toDoubleArray()
            val result = Tempo2Result(path, median(values), percentile(values, 0.95), reactions, reactions.size)
            report(
                TAG2,
                "path=$path medianMs=${format(result.medianMs)} p95Ms=${format(result.p95Ms)} " +
                    "validSteps=${result.validSteps}/$REPEATS",
            )
            return result
        } finally {
            release(deck)
            file.delete()
        }
    }

    /**
     * Ten minutes at rate 128/124, after two minutes at rate 1.00 on the same path.
     * The raw error compares currentPosition with nanoTime. The output clock is not
     * nanoTime, so the reported error is raw minus that baseline.
     */
    fun measureTempo3(
        context: Context,
        masterTempo: Boolean,
        audioTrack: Boolean = false,
        minutes: Int = 10,
    ): Tempo3Result {
        val mode = if (masterTempo) "mt" else "vinyl"
        val path = if (audioTrack) "audiotrack" else "sonic"
        val rate = 128.0 / 124.0
        report(TAG3, "path=$path mode=$mode minutes=$minutes baselineMinutes=$BASELINE_MINUTES start")
        val mediaMs = BASELINE_MINUTES * 60_000L + (minutes * 60_000L * rate).toLong() + 40_000L
        val file = toneFile(context, "tempo3-$path-$mode.wav", mediaMs)
        val deck = open(context, file, DeckId.A, audioTrack, masterTempo = masterTempo, rate = 1.0)
        try {
            awaitMoving(deck)
            val baseline = clockRun(deck, 1.0, BASELINE_MINUTES).last()
            report(TAG3, "path=$path mode=$mode baseline=${format(baseline)} baselineMinutes=$BASELINE_MINUTES")
            onMain {
                deck.tempo = deck.tempo.copy(rate = rate, masterTempo = masterTempo)
                deck.applyTempo()
            }
            val raws = clockRun(deck, rate, minutes)
            val corrected = raws.map { TempoMath.correctedClockError(it, baseline) }
            for (minute in raws.indices) {
                report(
                    TAG3,
                    "path=$path mode=$mode minute=${minute + 1} raw=${format(raws[minute])} " +
                        "baseline=${format(baseline)} corrected=${format(corrected[minute])}",
                )
            }
            val result = Tempo3Result(mode, corrected.last(), raws.last(), baseline, corrected)
            report(
                TAG3,
                "path=$path mode=$mode raw=${format(result.rawError)} baseline=${format(result.baselineError)} " +
                    "corrected=${format(result.endError)} minutes=$minutes",
            )
            return result
        } finally {
            release(deck)
            file.delete()
        }
    }

    /**
     * Two decks, 120 against 126, held by the same lock step the engine uses.
     * The logged phase is the median of three readings, because one currentPosition
     * sample jumps by about 15 ms on this tablet. Loopback recording is not part of this run.
     */
    fun measureTempo5(context: Context, minutes: Int = 10): Tempo5Result {
        report(TAG5, "path=audiotrack start")
        val file = toneFile(context, "tempo5.wav", minutes * 60_000L + 30_000L)
        val leader = open(context, file, DeckId.A, audioTrack = true, masterTempo = false, rate = 1.0)
        val follower = open(
            context,
            file,
            DeckId.B,
            audioTrack = true,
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
            onMain {
                leader.applyTempo()
                follower.applyTempo()
            }
            report(TAG5, "path=audiotrack speeds=${speeds(leader, follower)}")
            var seekLatencyMs = 50L
            seekLatencyMs = seekLocked(follower, leader, seekLatencyMs)
            val started = System.nanoTime()
            var lastSlipAt = 0L
            var lastLoggedSecond = -1
            val samples = ArrayList<Pair<Double, Double>>()
            while (elapsedMs(started) < minutes * 60_000L) {
                val now = SystemClock.elapsedRealtime()
                val second = (elapsedMs(started) / 1000L).toInt()
                val logNow = second != lastLoggedSecond
                val lockDue = !onMain { follower.nudging() } && now - lastSlipAt >= 500L
                if (logNow || lockDue) {
                    val reading = stableSlip(follower, leader)
                    if (logNow) {
                        lastLoggedSecond = second
                        val minute = elapsedMs(started) / 60_000.0
                        samples += minute to reading.heard
                        report(TAG5, "tSec=$second slipMs=${format(reading.heard)}")
                    }
                    if (lockDue) {
                        lastSlipAt = now
                        when (val move = TempoMath.lockMove(reading.heard, onMain { follower.tempo.masterTempo })) {
                            LockMove.Hold -> Unit
                            LockMove.Seek -> seekLatencyMs = seekLocked(follower, leader, seekLatencyMs)
                            is LockMove.Nudge -> onMain { follower.nudge(move.factor) }
                        }
                    }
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
                "path=audiotrack medianMs=${format(result.medianMs)} maxAbsMs=${format(result.maxAbsMs)} " +
                    "trendMsPerMin=${format(result.trendMsPerMin)} scoredFromSec=2 samples=3",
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

    private fun sampleClock(deck: DeckPlayer, durationMs: Long): ArrayList<Pair<Long, Long>> {
        val samples = ArrayList<Pair<Long, Long>>((durationMs / 10).toInt() + 2)
        val end = System.nanoTime() + durationMs * 1_000_000L
        while (System.nanoTime() < end) {
            val tick = System.nanoTime()
            samples += onMain { System.nanoTime() to deck.position() }
            val waitMs = (tick + 10_000_000L - System.nanoTime()) / 1_000_000L
            if (waitMs > 0L) Thread.sleep(waitMs)
        }
        return samples
    }

    private fun fitStep(
        before: List<Pair<Long, Long>>,
        after: List<Pair<Long, Long>>,
        t0: Long,
    ): RateBreakpoint {
        val count = before.size + after.size
        val times = DoubleArray(count)
        val positions = DoubleArray(count)
        var index = 0
        for ((nanos, position) in before) {
            times[index] = (nanos - t0) / 1_000_000.0
            positions[index] = position.toDouble()
            index++
        }
        for ((nanos, position) in after) {
            times[index] = (nanos - t0) / 1_000_000.0
            positions[index] = position.toDouble()
            index++
        }
        return TempoMath.fitRateBreakpoint(times, positions, 1.0, TARGET_RATE)
    }

    /**
     * Seek onto the leader's phase, including the time the seek itself takes.
     * The decision uses the median of three readings. A single sample of currentPosition
     * jumps by about 15 ms, so it cannot tell a landed seek from one that has not moved.
     */
    private fun seekLocked(follower: DeckPlayer, leader: DeckPlayer, latencyMs: Long, attempt: Int = 0): Long {
        val before = stableSlip(follower, leader)
        if (abs(before.heard) <= 8.0) {
            report(TAG5, "action=seek skip slipMs=${format(before.heard)} attempt=${attempt + 1}")
            return latencyMs
        }
        val rate = onMain { leader.tempo.rate }
        val lead = (latencyMs * rate).toLong()
        val target = onMain {
            SyncMath.alignedPositionMs(
                thisPositionMs = follower.position(),
                thisFirstBeatMs = follower.firstBeatMs ?: 0L,
                thisBpm = follower.bpm ?: 126f,
                otherPositionMs = leader.position() + lead,
                otherFirstBeatMs = leader.firstBeatMs ?: 0L,
                otherBpm = leader.bpm ?: 120f,
                thisDurationMs = follower.duration(),
            )
        }
        val landed = CountDownLatch(1)
        onMain { follower.seekTo(target) { landed.countDown() } }
        landed.await(400, TimeUnit.MILLISECONDS)
        val deadline = SystemClock.elapsedRealtime() + 200L
        while (SystemClock.elapsedRealtime() < deadline) {
            val near = onMain { abs(follower.position() - target) <= 35L }
            if (near) break
            Thread.sleep(8)
        }
        val after = stableSlip(follower, leader)
        val updated = (lead + after.media).coerceIn(0L, 180L)
        report(
            TAG5,
            "action=seek attempt=${attempt + 1} leadMs=$lead mediaSlipMs=${after.media} " +
                "slipMs=${format(after.heard)} latencyMs=$updated",
        )
        if (abs(after.heard) > 8.0 && attempt < 3) {
            return seekLocked(follower, leader, updated, attempt + 1)
        }
        return updated
    }

    private data class SlipReading(val heard: Double, val media: Long)

    /** Three readings, 40 ms apart. The lock and the log both use the middle one. */
    private fun stableSlip(follower: DeckPlayer, leader: DeckPlayer): SlipReading {
        val heard = DoubleArray(3)
        val media = LongArray(3)
        for (index in 0..2) {
            if (index > 0) Thread.sleep(40)
            val sample = readSlip(follower, leader)
            heard[index] = sample.heard
            media[index] = sample.media
        }
        heard.sort()
        media.sort()
        return SlipReading(heard[1], media[1])
    }

    private fun speeds(leader: DeckPlayer, follower: DeckPlayer): String {
        val start = onMain { leader.position() to follower.position() }
        Thread.sleep(1_000)
        val end = onMain { leader.position() to follower.position() }
        val leaderSpeed = (end.first - start.first) / 1_000.0
        val followerSpeed = (end.second - start.second) / 1_000.0
        return "leader=${format(leaderSpeed)} follower=${format(followerSpeed)} targetFollower=${format(onMain { follower.tempo.rate })}"
    }

    private fun clockRun(deck: DeckPlayer, rate: Double, minutes: Int): DoubleArray {
        val start = onMain { System.nanoTime() to deck.position().toDouble() }
        val errors = DoubleArray(minutes)
        for (minute in 1..minutes) {
            sleepUntil(start.first, minute * 60_000L)
            val sample = onMain { System.nanoTime() to deck.position().toDouble() }
            errors[minute - 1] = clockError(sample.second, start.second, start.first, rate, sample.first)
        }
        return errors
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

    private fun readSlip(follower: DeckPlayer, leader: DeckPlayer): SlipReading = onMain {
        val media = SyncMath.phaseSlipMs(
            thisPositionMs = follower.position(),
            thisFirstBeatMs = follower.firstBeatMs ?: 0L,
            thisBpm = follower.bpm ?: 126f,
            otherPositionMs = leader.position(),
            otherFirstBeatMs = leader.firstBeatMs ?: 0L,
            otherBpm = leader.bpm ?: 120f,
            thisDurationMs = follower.duration(),
        )
        SlipReading(TempoMath.heardSlipMs(media, follower.tempo.rate), media)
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
    private const val BASELINE_MINUTES = 2
    const val TAG2 = "TEMPO2"
    const val TAG3 = "TEMPO3"
    const val TAG5 = "TEMPO5"
}

data class Tempo2Result(
    val path: String,
    val medianMs: Double,
    val p95Ms: Double,
    val samplesMs: List<Double>,
    val validSteps: Int,
)

data class Tempo3Result(
    val mode: String,
    val endError: Double,
    val rawError: Double,
    val baselineError: Double,
    val errors: List<Double>,
)

data class Tempo5Result(val medianMs: Double, val maxAbsMs: Double, val trendMsPerMin: Double)

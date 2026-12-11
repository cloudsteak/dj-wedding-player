package app.weddingcue

import app.weddingcue.engine.BeatGrid
import app.weddingcue.engine.SyncMath
import org.junit.Assert.fail
import org.junit.Test
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * T1 (kódelemzés 8/1). The generator is the Kotlin port of `port_beatgrid.py` `synth()`.
 * The bass envelope matches `TrackAnalyzer`: 140 Hz low-pass, absolute value, mean of
 * `sampleRate/200` hops. Acceptance: |ΔBPM| ≤ 0.01, max grid error ≤ 3 ms over
 * 4 minutes, correct octave on every tempo.
 *
 * Noise is a seeded Gaussian (`java.util.Random`). It is not bit-identical to NumPy's
 * PCG64. Kick timing, levels, and the bass gate follow `synth()`.
 */
class BeatGridTest {
    @Test(timeout = 300_000)
    fun t1SyntheticKickGridStaysWithinTolerance() {
        val rows = CASES.map { (bpm, firstBeatSec) -> measure(bpm, firstBeatSec) }
        val report = formatReport(rows)
        println(report)
        val failed = rows.count { !it.passes }
        if (failed > 0) {
            fail("T1: $failed of ${rows.size} tempos outside tolerance.\n$report")
        }
    }

    private fun measure(trueBpm: Double, firstBeatSec: Double): Row {
        val pcm = SyntheticKickTrack.synth(trueBpm, firstBeatSec)
        val (bass, hopMs) = SyntheticKickTrack.bassEnvelope(pcm)
        val detected = BeatGrid.detect(bass, hopMs)
        if (detected == null) {
            return Row(trueBpm, null, null, null, null, null, octaveOk = false)
        }
        val truePeriodMs = 60_000.0 / trueBpm
        val detectedPeriodMs = SyncMath.periodMs(detected.bpm)
        val beatCount = ((DURATION_SEC - firstBeatSec - 0.3) * 1000.0 / truePeriodMs).toInt()
        val errors = DoubleArray(beatCount)
        for (index in 0 until beatCount) {
            val truthMs = firstBeatSec * 1000.0 + index * truePeriodMs
            val k = ((truthMs - detected.firstBeatMs) / detectedPeriodMs).roundToLong()
            errors[index] = detected.firstBeatMs + k * detectedPeriodMs - truthMs
        }
        val absolute = errors.map { abs(it) }.sorted()
        val median = if (absolute.isEmpty()) {
            null
        } else if (absolute.size % 2 == 1) {
            absolute[absolute.size / 2]
        } else {
            (absolute[absolute.size / 2 - 1] + absolute[absolute.size / 2]) / 2.0
        }
        val maxError = absolute.lastOrNull()
        val within10 = if (absolute.isEmpty()) {
            null
        } else {
            100.0 * absolute.count { it <= 10.0 } / absolute.size
        }
        val ratio = detected.bpm.toDouble() / trueBpm
        val octaveOk = ratio > 1.0 / sqrt(2.0) && ratio < sqrt(2.0)
        return Row(
            trueBpm = trueBpm,
            detectedBpm = detected.bpm.toDouble(),
            deltaBpm = detected.bpm.toDouble() - trueBpm,
            medianAbsMs = median,
            maxAbsMs = maxError,
            within10MsPercent = within10,
            octaveOk = octaveOk,
        )
    }

    private fun formatReport(rows: List<Row>): String = buildString {
        appendLine("T1 synthetic kick tracks, 4 min, BeatGrid.detect as it is now")
        appendLine(
            String.format(
                Locale.US,
                "%8s %9s %8s %10s %10s %8s %8s",
                "trueBPM",
                "detBPM",
                "dBPM",
                "med|err|",
                "max|err|",
                "<=10ms",
                "octave",
            ),
        )
        for (row in rows) {
            appendLine(
                String.format(
                    Locale.US,
                    "%8.2f %9s %8s %10s %10s %7s%% %8s",
                    row.trueBpm,
                    row.detectedBpm?.let { String.format(Locale.US, "%9.3f", it) } ?: "     null",
                    row.deltaBpm?.let { String.format(Locale.US, "%+8.3f", it) } ?: "    null",
                    row.medianAbsMs?.let { String.format(Locale.US, "%7.1f ms", it) } ?: "      null",
                    row.maxAbsMs?.let { String.format(Locale.US, "%7.1f ms", it) } ?: "      null",
                    row.within10MsPercent?.let { String.format(Locale.US, "%7.0f", it) } ?: "   null",
                    if (row.octaveOk) "ok" else "octave",
                ),
            )
        }
        val octaveHits = rows.count { it.octaveOk }
        appendLine("threshold: |dBPM| <= 0.01, max|err| <= 3 ms over 4 min, octave ${rows.size}/${rows.size}")
        appendLine("octave hits: $octaveHits/${rows.size}")
    }

    private data class Row(
        val trueBpm: Double,
        val detectedBpm: Double?,
        val deltaBpm: Double?,
        val medianAbsMs: Double?,
        val maxAbsMs: Double?,
        val within10MsPercent: Double?,
        val octaveOk: Boolean,
    ) {
        val passes: Boolean =
            deltaBpm != null &&
                maxAbsMs != null &&
                abs(deltaBpm) <= 0.01 &&
                maxAbsMs <= 3.0 &&
                octaveOk
    }

    private companion object {
        const val DURATION_SEC = 240.0

        /** The eight tempos measured in kódelemzés chapter 1, including 122.37, 87.5, and 174. */
        val CASES = listOf(
            128.0 to 0.3712,
            124.0 to 0.5,
            122.37 to 0.211,
            95.0 to 0.83,
            174.0 to 0.1,
            87.5 to 1.234,
            100.0 to 0.05,
            140.0 to 0.42,
        )
    }
}

/**
 * Four-minute kick / snare / hat track with a known constant grid.
 * Port of `specifications/port_beatgrid.py` `synth()` and of the bass envelope in `TrackAnalyzer`.
 */
internal object SyntheticKickTrack {
    const val SAMPLE_RATE = 44_100

    fun synth(
        bpm: Double,
        firstBeatSec: Double,
        durationSec: Double = 240.0,
        seed: Long = 0L,
    ): FloatArray {
        val random = java.util.Random(seed)
        val sampleCount = (durationSec * SAMPLE_RATE).toInt()
        val mix = DoubleArray(sampleCount)
        val periodSec = 60.0 / bpm
        val kick = kick(SAMPLE_RATE)
        val hat = burst(random, (0.04 * SAMPLE_RATE).toInt(), decay = 120.0, gain = 0.25)
        val snare = burst(random, (0.15 * SAMPLE_RATE).toInt(), decay = 25.0, gain = 0.5)
        var beat = 0
        while (true) {
            val time = firstBeatSec + beat * periodSec
            if (time >= durationSec - 0.3) break
            val at = nearestSample(time)
            add(mix, at, kick)
            if (beat % 2 == 1) add(mix, at, snare)
            add(mix, nearestSample(time + periodSec / 2.0), hat)
            beat++
        }
        val gatePeriod = periodSec * 4.0
        for (index in mix.indices) {
            val t = index.toDouble() / SAMPLE_RATE
            val gate = sin(2.0 * PI * t / gatePeriod) > 0.0
            if (gate) mix[index] += 0.05 * sin(2.0 * PI * 110.0 * t)
        }
        var peak = 0.0
        for (sample in mix) peak = max(peak, abs(sample))
        val scale = if (peak == 0.0) 0.0 else 0.9 / peak
        return FloatArray(mix.size) { (mix[it] * scale).toFloat() }
    }

    /** 140 Hz low-pass, absolute value, mean over `sampleRate/200` samples. Same chain as analysis. */
    fun bassEnvelope(pcm: FloatArray, sampleRate: Int = SAMPLE_RATE): Pair<FloatArray, Float> {
        val hop = max(1, sampleRate / 200)
        val hopMs = hop * 1000f / sampleRate.coerceAtLeast(1)
        val lowPass = AnalysisLowPass(sampleRate, 140.0)
        val frames = pcm.size / hop
        val bass = FloatArray(frames)
        var sum = 0.0
        var count = 0
        var frame = 0
        for (sample in pcm) {
            sum += abs(lowPass.process(sample)).toDouble()
            count++
            if (count >= hop) {
                bass[frame] = (sum / count).toFloat()
                frame++
                sum = 0.0
                count = 0
                if (frame == frames) break
            }
        }
        return bass to hopMs
    }

    private fun kick(sampleRate: Int): DoubleArray {
        val length = (0.25 * sampleRate).toInt()
        val out = DoubleArray(length)
        var phase = 0.0
        for (index in 0 until length) {
            val t = index.toDouble() / sampleRate
            val frequency = 50.0 + 70.0 * exp(-t * 40.0)
            phase += frequency
            out[index] = sin(2.0 * PI * phase / sampleRate) * exp(-t * 14.0)
        }
        return out
    }

    private fun burst(
        random: java.util.Random,
        length: Int,
        decay: Double,
        gain: Double,
    ): DoubleArray {
        val out = DoubleArray(length)
        for (index in 0 until length) {
            val t = index.toDouble() / SAMPLE_RATE
            out[index] = random.nextGaussian() * exp(-t * decay) * gain
        }
        return out
    }

    /** Python 3 `round` (half to even) then truncate toward zero, for a non-negative sample index. */
    private fun nearestSample(timeSec: Double): Int {
        val exact = timeSec * SAMPLE_RATE
        val base = floor(exact)
        val fraction = exact - base
        val rounded = when {
            fraction > 0.5 -> base + 1.0
            fraction < 0.5 -> base
            else -> if (base.toLong() % 2L == 0L) base else base + 1.0
        }
        return rounded.toInt()
    }

    private fun add(dest: DoubleArray, start: Int, src: DoubleArray) {
        if (start >= dest.size) return
        val from = max(start, 0)
        val count = minOf(src.size - (from - start), dest.size - from)
        for (index in 0 until count) dest[from + index] += src[index + (from - start)]
    }
}

/** Direct-form-II low-pass used by `TrackAnalyzer` for the beat-grid bass envelope. */
private class AnalysisLowPass(sampleRate: Int, freq: Double) {
    private val b0: Double
    private val b1: Double
    private val b2: Double
    private val a1: Double
    private val a2: Double
    private var z1 = 0.0
    private var z2 = 0.0

    init {
        val rate = sampleRate.coerceAtLeast(8_000)
        val cut = freq.coerceIn(20.0, rate * 0.45)
        val w0 = 2.0 * PI * cut / rate
        val cosine = cos(w0)
        val alpha = sin(w0) / (2.0 * (1.0 / sqrt(2.0)))
        val raw0 = (1.0 - cosine) / 2.0
        val raw1 = 1.0 - cosine
        val raw2 = (1.0 - cosine) / 2.0
        val a0 = 1.0 + alpha
        b0 = raw0 / a0
        b1 = raw1 / a0
        b2 = raw2 / a0
        a1 = (-2.0 * cosine) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun process(x: Float): Float {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y.toFloat()
    }
}

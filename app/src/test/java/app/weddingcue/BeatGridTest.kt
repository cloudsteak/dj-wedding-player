package app.weddingcue

import app.weddingcue.engine.BandSplit
import app.weddingcue.engine.BeatGrid
import app.weddingcue.engine.Biquad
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
import kotlin.math.pow
import kotlin.math.roundToInt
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
    fun legacyDetectorOnTheEightTemposShowsLargeError() {
        val rows = CASES.map { (bpm, firstBeatSec) ->
            measure(bpm, firstBeatSec, detect = LEGACY)
        }
        val report = formatReport("LegacyBeatGrid from 33d51ba, clean 4 min", rows)
        println(report)
        val octaveAt174 = rows.first { it.trueBpm == 174.0 }.octaveOk
        val worst = rows.mapNotNull { it.maxAbsMs }.maxOrNull() ?: 0.0
        if (octaveAt174 || worst < 30.0) {
            fail(
                "LegacyBeatGrid did not show the old error (want an octave miss at 174 " +
                    "and max grid error in the tens of ms). The measurement may be wrong.\n$report",
            )
        }
    }

    /**
     * The 140 BPM two-timbre track used to return no grid. This records the coarse
     * autocorrelation before any fix: the strongest lag, its BPM, and whether the
     * half-period lag sits under the old 0.6 floor.
     */
    @Test(timeout = 120_000)
    fun twoKickAt140CoarsePeakSitsOnTheTwoBeatLag() {
        val pcm = SyntheticKickTrack.synth(140.0, 0.42, alternateKicks = true)
        val (bass, hopMs) = SyntheticKickTrack.bassEnvelope(pcm)
        val onset = FloatArray(bass.size)
        for (index in 1 until bass.size) {
            val delta = bass[index] - bass[index - 1]
            if (delta > 0f) onset[index] = delta
        }
        val minLag = (60_000f / 180f / hopMs).roundToInt().coerceAtLeast(1)
        val maxLag = (60_000f / 70f / hopMs).roundToInt().coerceAtMost(onset.size / 2)
        val raw = DoubleArray(maxLag + 1)
        val values = onset.map { it.toDouble() }.toDoubleArray()
        for (lag in minLag..maxLag) {
            var sum = 0.0
            var index = 0
            while (index + lag < values.size) {
                sum += values[index] * values[index + lag]
                index++
            }
            raw[lag] = sum / (values.size - lag)
        }
        val bestLag = (minLag..maxLag).maxBy { raw[it] }
        val bestBpm = 60_000.0 / (bestLag * hopMs)
        val halfLag = bestLag / 2
        val halfRaw = if (halfLag in raw.indices) raw[halfLag] else 0.0
        val floor = raw[bestLag] * 0.6
        println(
            String.format(
                Locale.US,
                "bestLag=%d bpm=%.3f raw=%.6f halfLag=%d halfRaw=%.6f floor=%.6f minLag=%d maxLag=%d",
                bestLag,
                bestBpm,
                raw[bestLag],
                halfLag,
                halfRaw,
                floor,
                minLag,
                maxLag,
            ),
        )
        check(bestBpm < 78.0) { "expected the strongest lag near a 2-beat period, bpm=$bestBpm" }
        check(halfRaw < floor) { "expected the 1-beat lag under the 0.6 floor" }
    }

    @Test(timeout = 300_000)
    fun stressedTracksStayWithinTolerance() {
        val setups = listOf(
            "noise -20 dB" to TrackSetup(noiseDb = -20.0),
            "humanize ±4 ms" to TrackSetup(humanizeMs = 4.0),
            "intro 16 + break 8" to TrackSetup(kickFreeIntroBeats = 16, kickFreeMiddleBeats = 8),
            "two kicks ±6 dB" to TrackSetup(alternateKicks = true),
            "48 kHz" to TrackSetup(sampleRate = 48_000),
        )
        val failed = StringBuilder()
        for ((name, setup) in setups) {
            val rows = CASES.map { (bpm, firstBeatSec) -> measure(bpm, firstBeatSec, setup) }
            val report = formatReport(name, rows)
            println(report)
            val bad = rows.filter { !it.passesHard }
            if (bad.isNotEmpty()) {
                failed.append(report).append('\n')
            }
        }
        if (failed.isNotEmpty()) {
            fail("Stressed tracks outside tolerance.\n$failed")
        }
    }

    @Test(timeout = 300_000)
    fun twoTimbresStayOnTheGridAtEveryTempo() {
        val equal = CASES.map { (bpm, first) ->
            measure(bpm, first, TrackSetup(alternateKicks = true, secondKickDb = 0.0))
        }
        val quieter = CASES.map { (bpm, first) ->
            measure(bpm, first, TrackSetup(alternateKicks = true, secondKickDb = -6.0))
        }
        val equalReport = formatReport("two timbres, equal level", equal)
        val quietReport = formatReport("two timbres, second kick -6 dB", quieter)
        println(equalReport)
        println(quietReport)
        val bad = equal.filter { !it.passesHard } + quieter.filter { !it.passesHard }
        if (bad.isNotEmpty()) {
            fail("Two-timbre tracks outside tolerance.\n$equalReport\n$quietReport")
        }
    }

    @Test
    fun silenceAndWhiteNoiseHaveNoGrid() {
        val silent = FloatArray(SyntheticKickTrack.SAMPLE_RATE * 20)
        val (silentBass, silentHop) = SyntheticKickTrack.bassEnvelope(silent)
        check(BeatGrid.detect(silentBass, silentHop) == null) { "silence must not produce a grid" }
        val random = java.util.Random(1L)
        val noise = FloatArray(SyntheticKickTrack.SAMPLE_RATE * 20) { random.nextGaussian().toFloat() * 0.1f }
        val (noiseBass, noiseHop) = SyntheticKickTrack.bassEnvelope(noise)
        check(BeatGrid.detect(noiseBass, noiseHop) == null) { "white noise must not produce a grid" }
    }

    @Test(timeout = 300_000)
    fun t1SyntheticKickGridStaysWithinTolerance() {
        val rows = CASES.map { (bpm, firstBeatSec) -> measure(bpm, firstBeatSec) }
        val report = formatReport("T1 clean, 4 min, current BeatGrid.detect", rows)
        println(report)
        val failed = rows.count { !it.passes }
        if (failed > 0) {
            fail("T1: $failed of ${rows.size} tempos outside tolerance.\n$report")
        }
    }

    private fun measure(
        trueBpm: Double,
        firstBeatSec: Double,
        setup: TrackSetup = TrackSetup(),
        detect: (FloatArray, Float) -> Pair<Float, Long>? = CURRENT,
    ): Row {
        val pcm = SyntheticKickTrack.synth(
            bpm = trueBpm,
            firstBeatSec = firstBeatSec,
            seed = 0L,
            sampleRate = setup.sampleRate,
            noiseDb = setup.noiseDb,
            humanizeMs = setup.humanizeMs,
            kickFreeIntroBeats = setup.kickFreeIntroBeats,
            kickFreeMiddleBeats = setup.kickFreeMiddleBeats,
            alternateKicks = setup.alternateKicks,
            secondKickDb = setup.secondKickDb,
        )
        val (bass, hopMs) = SyntheticKickTrack.bassEnvelope(pcm, setup.sampleRate)
        val detected = detect(bass, hopMs)
        if (detected == null) {
            return Row(trueBpm, null, null, null, null, null, octaveOk = false)
        }
        val detectedPeriodMs = SyncMath.periodMs(detected.first)
        val errors = errorsToNearestGridLine(
            trueBpm = trueBpm,
            firstBeatSec = firstBeatSec,
            detectedFirstBeatMs = detected.second,
            detectedPeriodMs = detectedPeriodMs,
        )
        val absolute = errors.map { abs(it) }.sorted()
        val signedMedian = medianOf(errors.toList())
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
        val ratio = detected.first.toDouble() / trueBpm
        val octaveOk = ratio > 1.0 / sqrt(2.0) && ratio < sqrt(2.0)
        return Row(
            trueBpm = trueBpm,
            detectedBpm = detected.first.toDouble(),
            deltaBpm = detected.first.toDouble() - trueBpm,
            medianAbsMs = median,
            maxAbsMs = maxError,
            within10MsPercent = within10,
            octaveOk = octaveOk,
            signedMedianMs = signedMedian,
        )
    }

    /**
     * Signed distance, in milliseconds, from every true beat to the nearest line of the
     * detected grid, over the whole 4 minutes.
     *
     * A true beat is `firstBeatSec + n / bpm`, for every n whose time is inside
     * `[0, 240s)`. The detected grid is the set of lines
     * `firstBeatMs + k * (60000 / detectedBpm)` for every integer k, including lines
     * before the stored first beat. `k` is rounded, so each true beat is compared with
     * the closest line, not with the detected first beat itself.
     * Positive means the grid line is later than the true beat.
     */
    private fun errorsToNearestGridLine(
        trueBpm: Double,
        firstBeatSec: Double,
        detectedFirstBeatMs: Long,
        detectedPeriodMs: Double,
    ): DoubleArray {
        val truePeriodMs = 60_000.0 / trueBpm
        val firstMs = firstBeatSec * 1000.0
        if (truePeriodMs <= 0.0 || detectedPeriodMs <= 0.0) return DoubleArray(0)
        val count = ((DURATION_SEC * 1000.0 - firstMs) / truePeriodMs).toInt()
        val errors = DoubleArray(count.coerceAtLeast(0))
        for (index in errors.indices) {
            val truthMs = firstMs + index * truePeriodMs
            val k = ((truthMs - detectedFirstBeatMs) / detectedPeriodMs).roundToLong()
            errors[index] = detectedFirstBeatMs + k * detectedPeriodMs - truthMs
        }
        return errors
    }

    private fun medianOf(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        return if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
    }

    private fun formatReport(title: String, rows: List<Row>): String = buildString {
        appendLine(title)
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
        val signedMedianMs: Double? = null,
    ) {
        val passes: Boolean =
            deltaBpm != null &&
                maxAbsMs != null &&
                abs(deltaBpm) <= 0.01 &&
                maxAbsMs <= 3.0 &&
                octaveOk

        /** Hard cases: median ≤ 3 ms, max ≤ 8 ms. The 8 ms cap sits above the ±4 ms kick jitter. */
        val passesHard: Boolean =
            deltaBpm != null &&
                medianAbsMs != null &&
                maxAbsMs != null &&
                abs(deltaBpm) <= 0.01 &&
                medianAbsMs <= 3.0 &&
                maxAbsMs <= 8.0 &&
                octaveOk
    }

    private data class TrackSetup(
        val sampleRate: Int = SyntheticKickTrack.SAMPLE_RATE,
        val noiseDb: Double? = null,
        val humanizeMs: Double = 0.0,
        val kickFreeIntroBeats: Int = 0,
        val kickFreeMiddleBeats: Int = 0,
        val alternateKicks: Boolean = false,
        val secondKickDb: Double? = null,
    )

    private companion object {
        val CURRENT: (FloatArray, Float) -> Pair<Float, Long>? = { bass, hopMs ->
            BeatGrid.detect(bass, hopMs)?.let { it.bpm to it.firstBeatMs }
        }
        val LEGACY: (FloatArray, Float) -> Pair<Float, Long>? = { bass, hopMs ->
            LegacyBeatGrid.detect(bass, hopMs)?.let { it.bpm to it.firstBeatMs }
        }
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
        sampleRate: Int = SAMPLE_RATE,
        noiseDb: Double? = null,
        humanizeMs: Double = 0.0,
        kickFreeIntroBeats: Int = 0,
        kickFreeMiddleBeats: Int = 0,
        alternateKicks: Boolean = false,
        secondKickDb: Double? = null,
        barAccentDb: Double? = null,
        barAccentPhase: Int = 0,
        bassGate: Boolean = true,
    ): FloatArray {
        val random = java.util.Random(seed)
        val stress = java.util.Random(seed xor 0x9E3779B97F4A7C15uL.toLong())
        val sampleCount = (durationSec * sampleRate).toInt()
        val mix = DoubleArray(sampleCount)
        val periodSec = 60.0 / bpm
        val lowKick = kick(sampleRate, bright = false)
        val highKick = if (alternateKicks) kick(sampleRate, bright = true) else lowKick
        val hat = burst(random, (0.04 * sampleRate).toInt(), sampleRate, decay = 120.0, gain = 0.25)
        val snare = burst(random, (0.15 * sampleRate).toInt(), sampleRate, decay = 25.0, gain = 0.5)
        val beatTimes = ArrayList<Double>()
        var beat = 0
        while (true) {
            val time = firstBeatSec + beat * periodSec
            if (time >= durationSec - 0.3) break
            beatTimes += time
            beat++
        }
        val middleStart = if (kickFreeMiddleBeats > 0) {
            (beatTimes.size / 2 - kickFreeMiddleBeats / 2).coerceAtLeast(0)
        } else {
            -1
        }
        for (index in beatTimes.indices) {
            val kickFree = index < kickFreeIntroBeats ||
                (middleStart >= 0 && index in middleStart until middleStart + kickFreeMiddleBeats)
            val shiftSec = if (humanizeMs > 0.0) {
                (stress.nextDouble() * 2.0 - 1.0) * (humanizeMs / 1000.0)
            } else {
                0.0
            }
            val time = beatTimes[index] + shiftSec
            if (!kickFree) {
                val drum = if (alternateKicks && index % 2 == 1) highKick else lowKick
                var gain = when {
                    alternateKicks && secondKickDb != null && index % 2 == 1 -> 10.0.pow(secondKickDb / 20.0)
                    alternateKicks && secondKickDb == null -> 10.0.pow(((stress.nextDouble() * 2.0 - 1.0) * 6.0) / 20.0)
                    else -> 1.0
                }
                if (barAccentDb != null && index % 4 == floorMod(barAccentPhase, 4)) {
                    gain *= 10.0.pow(barAccentDb / 20.0)
                    add(mix, nearestSample(time, sampleRate), hat, 4.0)
                }
                add(mix, nearestSample(time, sampleRate), drum, gain)
            }
            if (index % 2 == 1) add(mix, nearestSample(beatTimes[index], sampleRate), snare)
            add(mix, nearestSample(beatTimes[index] + periodSec / 2.0, sampleRate), hat)
        }
        if (bassGate) {
            val gatePeriod = periodSec * 4.0
            for (index in mix.indices) {
                val t = index.toDouble() / sampleRate
                val gate = sin(2.0 * PI * t / gatePeriod) > 0.0
                if (gate) mix[index] += 0.05 * sin(2.0 * PI * 110.0 * t)
            }
        }
        if (noiseDb != null) {
            var sumSq = 0.0
            for (sample in mix) sumSq += sample * sample
            val rms = sqrt(sumSq / mix.size).coerceAtLeast(1e-12)
            val noiseRms = rms * 10.0.pow(noiseDb / 20.0)
            for (index in mix.indices) mix[index] += stress.nextGaussian() * noiseRms
        }
        var peak = 0.0
        for (sample in mix) peak = max(peak, abs(sample))
        val scale = if (peak == 0.0) 0.0 else 0.9 / peak
        return FloatArray(mix.size) { (mix[it] * scale).toFloat() }
    }

    /**
     * Kicks on a tempo that moves linearly from [startBpm] to [endBpm].
     * Beat 0 is at [firstBeatSec].
     */
    fun synthDrifting(
        startBpm: Double,
        endBpm: Double,
        firstBeatSec: Double,
        durationSec: Double = 240.0,
        sampleRate: Int = SAMPLE_RATE,
    ): FloatArray {
        val sampleCount = (durationSec * sampleRate).toInt()
        val mix = DoubleArray(sampleCount)
        val drum = kick(sampleRate, bright = false)
        val slope = (endBpm - startBpm) / durationSec
        var beat = 0
        while (true) {
            val time = beatTime(beat, firstBeatSec, startBpm, slope)
            if (time >= durationSec - 0.3) break
            add(mix, nearestSample(time, sampleRate), drum)
            beat++
        }
        var peak = 0.0
        for (sample in mix) peak = max(peak, abs(sample))
        val scale = if (peak == 0.0) 0.0 else 0.9 / peak
        return FloatArray(mix.size) { (mix[it] * scale).toFloat() }
    }

    private fun beatTime(beat: Int, firstBeatSec: Double, startBpm: Double, slopePerSec: Double): Double {
        if (beat == 0) return firstBeatSec
        if (abs(slopePerSec) < 1e-9) return firstBeatSec + beat * 60.0 / startBpm
        val discriminant = startBpm * startBpm + 2.0 * slopePerSec * 60.0 * beat
        return firstBeatSec + (-startBpm + sqrt(discriminant)) / slopePerSec
    }

    private fun floorMod(value: Int, modulo: Int): Int {
        val mod = value % modulo
        return if (mod < 0) mod + modulo else mod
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

    data class Bands(
        val bass: FloatArray,
        val low: FloatArray,
        val mid: FloatArray,
        val high: FloatArray,
        val hopMs: Float,
    )

    /** Same hop and band split the analyzer stores for downbeat scoring. */
    fun bands(pcm: FloatArray, sampleRate: Int = SAMPLE_RATE): Bands {
        val hop = max(1, sampleRate / 200)
        val hopMs = hop * 1000f / sampleRate.coerceAtLeast(1)
        val split = BandSplit(sampleRate)
        val beatLow = Biquad.lowpass(sampleRate, 140.0)
        val frames = pcm.size / hop
        val bass = FloatArray(frames)
        val low = FloatArray(frames)
        val mid = FloatArray(frames)
        val high = FloatArray(frames)
        var bassSum = 0.0
        var lowSum = 0.0
        var midSum = 0.0
        var highSum = 0.0
        var count = 0
        var frame = 0
        for (sample in pcm) {
            bassSum += abs(beatLow.process(sample)).toDouble()
            lowSum += abs(split.low(sample)).toDouble()
            midSum += abs(split.mid(sample)).toDouble()
            highSum += abs(split.high(sample)).toDouble()
            count++
            if (count >= hop) {
                bass[frame] = (bassSum / count).toFloat()
                low[frame] = (lowSum / count).toFloat()
                mid[frame] = (midSum / count).toFloat()
                high[frame] = (highSum / count).toFloat()
                frame++
                bassSum = 0.0
                lowSum = 0.0
                midSum = 0.0
                highSum = 0.0
                count = 0
                if (frame == frames) break
            }
        }
        return Bands(bass, low, mid, high, hopMs)
    }

    /** [bright] is a second timbre: higher start, faster sweep. The dull kick matches `synth()`. */
    private fun kick(sampleRate: Int, bright: Boolean): DoubleArray {
        val length = (0.25 * sampleRate).toInt()
        val out = DoubleArray(length)
        var phase = 0.0
        val base = if (bright) 90.0 else 50.0
        val sweep = if (bright) 160.0 else 70.0
        val sweepRate = if (bright) 70.0 else 40.0
        val ampRate = if (bright) 22.0 else 14.0
        for (index in 0 until length) {
            val t = index.toDouble() / sampleRate
            val frequency = base + sweep * exp(-t * sweepRate)
            phase += frequency
            out[index] = sin(2.0 * PI * phase / sampleRate) * exp(-t * ampRate)
        }
        return out
    }

    private fun burst(
        random: java.util.Random,
        length: Int,
        sampleRate: Int,
        decay: Double,
        gain: Double,
    ): DoubleArray {
        val out = DoubleArray(length)
        for (index in 0 until length) {
            val t = index.toDouble() / sampleRate
            out[index] = random.nextGaussian() * exp(-t * decay) * gain
        }
        return out
    }

    /** Python 3 `round` (half to even) then truncate toward zero, for a non-negative sample index. */
    private fun nearestSample(timeSec: Double, sampleRate: Int): Int {
        val exact = timeSec * sampleRate
        val base = floor(exact)
        val fraction = exact - base
        val rounded = when {
            fraction > 0.5 -> base + 1.0
            fraction < 0.5 -> base
            else -> if (base.toLong() % 2L == 0L) base else base + 1.0
        }
        return rounded.toInt()
    }

    private fun add(dest: DoubleArray, start: Int, src: DoubleArray, gain: Double = 1.0) {
        if (start >= dest.size) return
        val from = max(start, 0)
        val count = minOf(src.size - (from - start), dest.size - from)
        for (index in 0 until count) dest[from + index] += src[index + (from - start)] * gain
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

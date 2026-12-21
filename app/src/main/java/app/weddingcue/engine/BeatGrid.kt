package app.weddingcue.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Beat grid from a bass envelope. A coarse detector seeds the tempo, then a fit
 * over the whole track sets the period and the phase. The stored beat is the
 * first grid line at or after 0 ms, so lines before the first audible kick
 * still land on the same grid.
 */
object BeatGrid {
    /** Bump when the detector changes, so stored grids are measured again. */
    const val VERSION = 9

    /**
     * The bass onset peaks after the kick. Subtracted once, after the fit.
     * Calibrated with the offset at 0 on clean 4-minute tracks that are not in
     * the test: 90 BPM at 0.27 s, 110 at 0.64 s, 126 at 0.18 s, 150 at 1.05 s.
     * Median signed error (nearest grid line minus the true beat) was
     * +1.000, +1.455, +1.000 and +1.000 ms. This constant is the median of those four.
     */
    private const val ODF_LATENCY_MS = 1.0
    private const val RHYTHM_RATIO = 3.0
    private const val LIMITED_RHYTHM_RATIO = 1.30

    data class Result(
        val bpm: Float,
        val firstBeatMs: Long,
        val downbeatBeatIndex: Int = 0,
        val downbeatConfident: Boolean = true,
        val tempoStable: Boolean = true,
    )

    fun detect(bass: FloatArray, hopMs: Float): Result? {
        val raw = detectOnce(bass, hopMs)
        // A 5 ms hop still follows the bass waveform. Smooth across about 60 ms
        // so a limited master shows kick onsets instead of the low-note cycle.
        val smoothed = detectOnce(smoothEnvelope(bass, hopMs), hopMs)
        if (raw == null) return smoothed?.let { alignToKick(bass, hopMs, it) }
        if (smoothed == null) return alignToKick(bass, hopMs, raw)
        val period = 60_000.0 / raw.bpm
        if (period <= 0.0 || !period.isFinite()) return alignToKick(bass, hopMs, raw)
        val phaseDelta = phaseDistance(raw.firstBeatMs, smoothed.firstBeatMs, period)
        // A few tens of milliseconds is the smoothing lag. A larger gap means one
        // of the two phases missed the kick, so keep whichever rise sits on the kick.
        if (phaseDelta <= 30.0) return alignToKick(bass, hopMs, raw)
        val tempoClose = abs(raw.bpm - smoothed.bpm) <= 1.5f
        if (!tempoClose) return alignToKick(bass, hopMs, raw)
        val first = wrapBeat(smoothed.firstBeatMs, period)
        val rawRise = kickRise(bass, hopMs, raw.bpm, raw.firstBeatMs)
        val smoothRise = kickRise(bass, hopMs, raw.bpm, first)
        val clearlyBetter = smoothRise > rawRise &&
            smoothRise >= rawRise + maxOf(0.001, abs(rawRise) * 0.5)
        if (!clearlyBetter) return alignToKick(bass, hopMs, raw)
        val stable = GridQuality.tempoStable(onsets(bass), hopMs, raw.bpm, first)
        return alignToKick(bass, hopMs, raw.copy(firstBeatMs = first, tempoStable = stable))
    }

    /**
     * A limited master can put the grid on the off-beat. The kick is the loud
     * quarter, so if the opposite half-beat is clearly louder, move there.
     */
    private fun alignToKick(bass: FloatArray, hopMs: Float, result: Result): Result {
        val period = 60_000.0 / result.bpm
        if (period <= 0.0 || !period.isFinite()) return result
        val here = kickLevel(bass, hopMs, result.bpm, result.firstBeatMs)
        val other = wrapBeat(result.firstBeatMs + round(period / 2.0).toLong(), period)
        val there = kickLevel(bass, hopMs, result.bpm, other)
        if (there <= here * 1.04 || there < here + 0.004) return result
        val stable = GridQuality.tempoStable(onsets(bass), hopMs, result.bpm, other)
        return result.copy(firstBeatMs = other, tempoStable = stable)
    }

    /** Mean smoothed bass on the grid. The kick body is louder than the gap before it. */
    private fun kickLevel(bass: FloatArray, hopMs: Float, bpm: Float, firstBeatMs: Long): Double {
        if (bass.isEmpty() || hopMs <= 0f || bpm <= 0f) return 0.0
        val smooth = smoothEnvelope(bass, hopMs)
        val period = 60_000.0 / bpm
        if (period <= 0.0 || !period.isFinite()) return 0.0
        var sum = 0.0
        var count = 0
        var time = firstBeatMs.toDouble().coerceAtLeast(0.0)
        val endMs = smooth.size * hopMs.toDouble()
        while (time < endMs) {
            val index = (time / hopMs).roundToInt().coerceIn(0, smooth.lastIndex)
            sum += smooth[index].toDouble()
            count++
            time += period
        }
        return if (count == 0) 0.0 else sum / count
    }

    private fun detectOnce(bass: FloatArray, hopMs: Float): Result? {
        detectOn(bass, hopMs, RHYTHM_RATIO)?.let { return it }
        return detectOn(smoothEnvelope(bass, hopMs), hopMs, LIMITED_RHYTHM_RATIO)
    }

    private fun phaseDistance(a: Long, b: Long, period: Double): Double {
        var delta = (a - b) % period
        if (delta > period / 2) delta -= period
        if (delta < -period / 2) delta += period
        return abs(delta)
    }

    /** Mean rise of the smoothed bass across each grid line. A kick starts on a rise. */
    private fun kickRise(bass: FloatArray, hopMs: Float, bpm: Float, firstBeatMs: Long): Double {
        if (bass.size < 8 || hopMs <= 0f || bpm <= 0f) return 0.0
        val smooth = smoothEnvelope(bass, hopMs)
        val period = 60_000.0 / bpm
        val look = (25f / hopMs).roundToInt().coerceAtLeast(2)
        if (smooth.size <= look * 2 || period <= 0.0 || !period.isFinite()) return 0.0
        var sum = 0.0
        var count = 0
        var time = firstBeatMs.toDouble().coerceAtLeast(0.0)
        val endMs = (smooth.size - look) * hopMs.toDouble()
        while (time < endMs) {
            val index = (time / hopMs).roundToInt().coerceIn(look, smooth.lastIndex - look)
            sum += (smooth[index + look] - smooth[index - look]).toDouble()
            count++
            time += period
        }
        return if (count == 0) 0.0 else sum / count
    }

    private fun wrapBeat(firstBeatMs: Long, period: Double): Long {
        if (period <= 0.0 || !period.isFinite()) return firstBeatMs.coerceAtLeast(0L)
        var value = firstBeatMs.toDouble()
        value -= floor(value / period) * period
        val millis = round(value).toLong()
        return if (millis >= period.roundToLong()) 0L else millis.coerceAtLeast(0L)
    }

    private fun detectOn(bass: FloatArray, hopMs: Float, rhythmRatio: Double): Result? {
        if (hopMs <= 0f || bass.size < (6_000f / hopMs).toInt()) return null
        val onset = onsets(bass)
        val minLag = (60_000f / 180f / hopMs).roundToInt().coerceAtLeast(1)
        val maxLag = (60_000f / 70f / hopMs).roundToInt().coerceAtMost(onset.size / 2)
        if (maxLag <= minLag) return null
        val raw = autocorrelate(onset, minLag, maxLag)
        val bestLag = (minLag..maxLag).maxBy { raw[it] }
        if (!hasRhythm(raw, minLag, maxLag, bestLag, rhythmRatio)) return null
        val chosen = choosePeriod(raw, bestLag, minLag, maxLag, onset, hopMs) ?: return null
        val period = 60_000.0 / chosen.bpm / hopMs
        val phase = bestPhase(onset, period) ?: 0.0
        val first = firstKick(bass, onset, period, phase, hopMs)
        val fitted = fitGrid(onset, hopMs, chosen.bpm.toDouble(), first.toDouble()) ?: return Result(chosen.bpm, first)
        val resolved = toResult(resolveOctave(onset, hopMs, fitted))
        val stable = GridQuality.tempoStable(onset, hopMs, resolved.bpm, resolved.firstBeatMs)
        return resolved.copy(tempoStable = stable)
    }

    private data class Tempo(val bpm: Float, val phaseScore: Double, val aboveFloor: Boolean = false)

    private fun onsets(bass: FloatArray): FloatArray {
        val onset = FloatArray(bass.size)
        for (index in 1 until bass.size) {
            val delta = bass[index] - bass[index - 1]
            if (delta > 0f) onset[index] = delta
        }
        return onset
    }

    private fun autocorrelate(onset: FloatArray, minLag: Int, maxLag: Int): DoubleArray {
        val scores = DoubleArray(maxLag + 1)
        for (lag in minLag..maxLag) {
            var sum = 0.0
            var count = 0
            var index = 0
            while (index + lag < onset.size) {
                sum += onset[index] * onset[index + lag]
                index++
                count++
            }
            if (count > 0) scores[lag] = sum / count
        }
        return scores
    }

    /**
     * Half, same, and double of the strongest lag all stay in the race.
     * A BPM outside 78–175 is doubled or halved until it fits. The 0.6 autocorrelation
     * floor only breaks a tie; phase score and the half-period ratio pick the tempo.
     */
    private fun choosePeriod(
        raw: DoubleArray,
        bestLag: Int,
        minLag: Int,
        maxLag: Int,
        onset: FloatArray,
        hopMs: Float,
    ): Tempo? {
        val floor = raw[bestLag] * 0.6
        var winner: Tempo? = null
        for (lag in intArrayOf(bestLag, bestLag / 2, bestLag * 2)) {
            if (lag < 1) continue
            val refined = if (lag in 1 until raw.lastIndex) parabolic(raw, lag) else lag.toDouble()
            if (!refined.isFinite() || refined <= 0.0) continue
            var bpm = foldTempo(60_000.0 / (refined * hopMs))
            if (!bpm.isFinite() || bpm <= 0.0) continue
            val period = 60_000.0 / bpm / hopMs
            val phase = bestPhase(onset, period)
            if (phase != null && midRatio(onset, phase, period) > 0.5 && bpm * 2.0 <= 175.0) {
                bpm *= 2.0
            }
            val keptPeriod = 60_000.0 / bpm / hopMs
            val keptPhase = bestPhase(onset, keptPeriod)
            val score = if (keptPhase == null) 0.0 else phaseScore(onset, keptPeriod, keptPhase)
            val aboveFloor = lag < raw.size && raw[lag] >= floor
            val candidate = Tempo(bpm.toFloat(), score, aboveFloor)
            val current = winner
            winner = when {
                current == null -> candidate
                candidate.phaseScore > current.phaseScore -> candidate
                candidate.phaseScore < current.phaseScore -> current
                candidate.aboveFloor && !current.aboveFloor -> candidate
                else -> current
            }
        }
        if (winner == null && raw[bestLag] > 0.0) {
            val bpm = foldTempo(60_000.0 / (bestLag * hopMs))
            if (bpm.isFinite() && bpm > 0.0) return Tempo(bpm.toFloat(), 0.0, true)
        }
        return winner
    }

    /** Double or halve until the tempo sits in 78–175. */
    private fun foldTempo(bpm: Double): Double {
        var value = bpm
        var guard = 0
        while (value < 78.0 && value * 2.0 <= 175.0 && guard++ < 6) value *= 2.0
        guard = 0
        while (value > 175.0 && value / 2.0 >= 78.0 && guard++ < 6) value /= 2.0
        return value
    }

    /**
     * A real period stands above the other lags. Silence and noise do not.
     * Limited masters peak around 1.4–2.1 times the mean; noise stays near 1.1.
     */
    private fun hasRhythm(
        raw: DoubleArray,
        minLag: Int,
        maxLag: Int,
        bestLag: Int,
        rhythmRatio: Double,
    ): Boolean {
        if (bestLag !in raw.indices || raw[bestLag] <= 0.0 || maxLag < minLag) return false
        var sum = 0.0
        var count = 0
        for (lag in minLag..maxLag) {
            sum += raw[lag]
            count++
        }
        if (count == 0) return false
        return raw[bestLag] > (sum / count) * rhythmRatio
    }

    /** Centered average, about 60 ms, so a limited master still shows the kick. */
    private fun smoothEnvelope(bass: FloatArray, hopMs: Float): FloatArray {
        val radius = (30f / hopMs).roundToInt().coerceIn(1, 8)
        val out = FloatArray(bass.size)
        for (index in bass.indices) {
            val from = (index - radius).coerceAtLeast(0)
            val to = (index + radius).coerceAtMost(bass.lastIndex)
            var sum = 0.0
            for (at in from..to) sum += bass[at]
            out[index] = (sum / (to - from + 1)).toFloat()
        }
        return out
    }

    private fun parabolic(scores: DoubleArray, lag: Int): Double {
        if (lag <= 0 || lag >= scores.lastIndex) return lag.toDouble()
        val left = scores[lag - 1]
        val mid = scores[lag]
        val right = scores[lag + 1]
        val denom = left - 2.0 * mid + right
        if (denom == 0.0) return lag.toDouble()
        val shift = 0.5 * (left - right) / denom
        if (shift.isNaN() || shift < -0.5 || shift > 0.5) return lag.toDouble()
        return lag + shift
    }

    private fun bestPhase(onset: FloatArray, period: Double): Double? {
        if (period < 1.0) return null
        val steps = period.toInt().coerceAtLeast(1)
        var best = 0.0
        var bestScore = -1.0
        for (phase in 0 until steps) {
            val score = phaseScore(onset, period, phase.toDouble())
            if (score > bestScore) {
                bestScore = score
                best = phase.toDouble()
            }
        }
        return if (bestScore <= 0.0) null else best
    }

    private fun phaseScore(onset: FloatArray, period: Double, phase: Double): Double {
        var sum = 0.0
        var count = 0
        var cursor = phase
        while (cursor < onset.size) {
            sum += at(onset, cursor)
            cursor += period
            count++
        }
        return if (count == 0) 0.0 else sum / count
    }

    /** First grid point where a real kick happens, skipping silence and off-grid clicks. */
    private fun firstKick(
        bass: FloatArray,
        onset: FloatArray,
        period: Double,
        phase: Double,
        hopMs: Float,
    ): Long {
        val hits = ArrayList<Double>()
        var cursor = phase
        while (cursor < onset.size) {
            hits.add(cursor)
            cursor += period
        }
        if (hits.isEmpty()) return (phase * hopMs).roundToLong().coerceAtLeast(0L)
        val strengths = hits.map { at(onset, it) }.sorted()
        val typical = strengths[(strengths.size * 0.7f).toInt().coerceIn(0, strengths.lastIndex)]
        val floor = typical * 0.22f
        val noise = noiseFloor(bass)
        for (hit in hits) {
            val index = hit.roundToInt().coerceIn(0, bass.lastIndex)
            if (bass[index] >= noise && at(onset, hit) >= floor) {
                return (hit * hopMs).roundToLong().coerceAtLeast(0L)
            }
        }
        return (hits.first() * hopMs).roundToLong().coerceAtLeast(0L)
    }

    private fun noiseFloor(bass: FloatArray): Float {
        val sorted = bass.copyOf()
        sorted.sort()
        val median = sorted[sorted.size / 2]
        return median * 0.2f
    }

    private fun at(values: FloatArray, index: Double): Float {
        val base = index.toInt()
        if (base >= values.lastIndex) return values[values.lastIndex]
        if (base < 0) return values[0]
        val fraction = (index - base).toFloat()
        return values[base] * (1f - fraction) + values[base + 1] * fraction
    }

    /**
     * Constant grid for the whole track. [bpm0] and [firstMs0] come from the coarse detector.
     * Returns null when there are not enough onsets to fit, so the caller keeps that seed.
     */
    private fun fitGrid(onset: FloatArray, hopMs: Float, bpm0: Double, firstMs0: Double): GridFit? {
        if (bpm0 <= 0.0 || hopMs <= 0f) return null
        val hop = hopMs.toDouble()
        var period = 60_000.0 / bpm0 / hop
        var t0 = firstMs0 / hop
        if (period < 1.0 || !period.isFinite() || !t0.isFinite()) return null
        val kMin = -(t0 / period).toInt()
        val kMax = ((onset.size - t0) / period).toInt()
        var span = 16
        var kept: List<Peak> = emptyList()
        while (true) {
            val ks = maxOf(kMin, -span)..minOf(kMax, span)
            val window = maxOf(2, (period * 0.2).toInt())
            val fitted = robustFit(peaksNear(onset, t0, period, ks, window), t0, period)
            t0 = fitted.t0
            period = fitted.period
            kept = fitted.peaks
            if (!t0.isFinite() || !period.isFinite() || period <= 1.0) return null
            if (span >= maxOf(-kMin, kMax)) break
            span *= 2
        }
        if (kept.size < 4) return null
        val free = 60_000.0 / (period * hop)
        if (!free.isFinite() || free <= 0.0) return null
        fun rmsAndPhase(bpm: Double): Pair<Double, Double>? {
            if (bpm <= 0.0 || !bpm.isFinite()) return null
            val spacing = 60_000.0 / bpm / hop
            val phases = DoubleArray(kept.size) { index -> kept[index].t - spacing * kept[index].k }
            val center = phases.average()
            val square = phases.sumOf { (it - center) * (it - center) }
            return sqrt(square / phases.size) * hop to center
        }
        val freeFit = rmsAndPhase(free) ?: return null
        val snapped = listOf(
            round(free),
            round(free * 2.0) / 2.0,
            round(free * 100.0) / 100.0,
        ).firstOrNull { candidate ->
            val score = rmsAndPhase(candidate) ?: return@firstOrNull false
            score.first <= freeFit.first + 1.0
        } ?: free
        val chosen = rmsAndPhase(snapped) ?: return null
        return GridFit(snapped, chosen.second * hop)
    }

    /** Half-time grids (174 heard as 87) are fit again at double tempo when the off-beat is as strong as the beat. */
    private fun resolveOctave(onset: FloatArray, hopMs: Float, fit: GridFit): GridFit {
        if (fit.bpm * 2.0 > 180.0) return fit
        val hop = hopMs.toDouble()
        val period = 60_000.0 / fit.bpm / hop
        val t0 = fit.originMs / hop
        if (period < 1.0 || midRatio(onset, t0, period) <= 0.5) return fit
        return fitGrid(onset, hopMs, fit.bpm * 2.0, fit.originMs) ?: fit
    }

    private fun midRatio(onset: FloatArray, t0: Double, period: Double): Double {
        val kMin = -(t0 / period).toInt()
        val kMax = ((onset.size - t0) / period).toInt()
        if (kMax <= kMin) return 0.0
        val ks = kMin until kMax
        val onBeat = peaksNear(onset, t0, period, ks, 2)
        val offBeat = peaksNear(onset, t0 + period / 2.0, period, ks, 2)
        if (onBeat.isEmpty() || offBeat.isEmpty()) return 0.0
        val onLevel = median(onBeat.map { it.strength })
        if (onLevel <= 0.0) return 0.0
        return median(offBeat.map { it.strength }) / onLevel
    }

    private fun toResult(fit: GridFit): Result {
        val period = 60_000.0 / fit.bpm
        val shifted = fit.originMs - ODF_LATENCY_MS
        val first = if (period > 0.0 && shifted.isFinite()) {
            shifted - floor(shifted / period) * period
        } else {
            shifted
        }
        val millis = if (first.isFinite()) round(first).toLong() else 0L
        return Result(fit.bpm.toFloat(), millis.coerceAtLeast(0L))
    }

    private fun peaksNear(onset: FloatArray, t0: Double, period: Double, ks: IntRange, window: Int): List<Peak> {
        val out = ArrayList<Peak>(ks.count())
        for (k in ks) {
            val center = t0 + k * period
            val lo = center.toInt() - window
            val hi = center.toInt() + window
            if (lo < 1 || hi >= onset.size - 1) continue
            var peak = lo
            for (index in lo..hi) if (onset[index] > onset[peak]) peak = index
            val left = onset[peak - 1]
            val mid = onset[peak]
            val right = onset[peak + 1]
            val denom = left - 2f * mid + right
            val raw = if (denom != 0f) 0.5f * (left - right) / denom else 0f
            val shift = if (raw.isNaN()) 0f else raw.coerceIn(-0.5f, 0.5f)
            out += Peak(k, peak + shift.toDouble(), mid)
        }
        return out
    }

    /** Least squares `t ≈ t0 + k·period`, after dropping the weakest 30% and then the outliers. */
    private fun robustFit(peaks: List<Peak>, t0Init: Double, periodInit: Double): LineFit {
        if (peaks.size < 4) return LineFit(t0Init, periodInit, peaks)
        val sorted = peaks.map { it.strength }.sorted()
        val cut = sorted[(sorted.size * 0.3).toInt().coerceIn(0, sorted.lastIndex)]
        var keep = peaks.filter { it.strength > cut }
        var t0 = t0Init
        var period = periodInit
        repeat(6) {
            if (keep.size < 4) return LineFit(t0, period, keep)
            val count = keep.size.toDouble()
            val meanK = keep.sumOf { it.k.toDouble() } / count
            val meanT = keep.sumOf { it.t } / count
            val covariance = keep.sumOf { (it.k - meanK) * (it.t - meanT) }
            val variance = keep.sumOf { (it.k - meanK) * (it.k - meanK) }
            if (variance == 0.0) return LineFit(t0, period, keep)
            period = covariance / variance
            t0 = meanT - period * meanK
            if (!period.isFinite() || !t0.isFinite() || period <= 1.0) return LineFit(t0Init, periodInit, keep)
            val next = keep.filter { abs(it.t - (t0 + period * it.k)) < 0.1 * period }
            if (next.size == keep.size) return LineFit(t0, period, keep)
            keep = next
        }
        return LineFit(t0, period, keep)
    }

    private fun median(values: List<Float>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid].toDouble()
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    private data class Peak(val k: Int, val t: Double, val strength: Float)

    private data class LineFit(val t0: Double, val period: Double, val peaks: List<Peak>)

    private data class GridFit(val bpm: Double, val originMs: Double)
}

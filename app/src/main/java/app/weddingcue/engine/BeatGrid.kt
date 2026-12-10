package app.weddingcue.engine

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Beat grid from a bass envelope. The period is the kick spacing, and the
 * first beat is the first kick that sits on that grid — not a loud click in the intro.
 */
object BeatGrid {
    /** Bump when the detector changes, so stored grids are measured again. */
    const val VERSION = 2

    data class Result(val bpm: Float, val firstBeatMs: Long)

    fun detect(bass: FloatArray, hopMs: Float): Result? {
        if (hopMs <= 0f || bass.size < (6_000f / hopMs).toInt()) return null
        val onset = onsets(bass)
        val minLag = (60_000f / 180f / hopMs).roundToInt().coerceAtLeast(1)
        val maxLag = (60_000f / 70f / hopMs).roundToInt().coerceAtMost(onset.size / 2)
        if (maxLag <= minLag) return null
        val raw = autocorrelate(onset, minLag, maxLag)
        val bestLag = (minLag..maxLag).maxBy { raw[it] }
        if (raw[bestLag] <= 0.0) return null
        val chosen = choosePeriod(raw, bestLag, minLag, maxLag, onset, hopMs) ?: return null
        val period = 60_000.0 / chosen.bpm / hopMs
        val phase = bestPhase(onset, period) ?: return null
        val first = firstKick(bass, onset, period, phase, hopMs)
        return Result(chosen.bpm, first)
    }

    private data class Tempo(val bpm: Float, val phaseScore: Double)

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

    /** Prefer the period whose beats actually land on the kicks, including half and double time. */
    private fun choosePeriod(
        raw: DoubleArray,
        bestLag: Int,
        minLag: Int,
        maxLag: Int,
        onset: FloatArray,
        hopMs: Float,
    ): Tempo? {
        val floor = raw[bestLag] * 0.6
        val candidates = ArrayList<Int>(3)
        for (lag in intArrayOf(bestLag, bestLag / 2, bestLag * 2)) {
            if (lag in minLag..maxLag && raw[lag] >= floor) candidates.add(lag)
        }
        var winner: Tempo? = null
        for (lag in candidates) {
            val refined = parabolic(raw, lag).coerceIn(minLag.toDouble(), maxLag.toDouble())
            val bpm = 60_000f / (refined.toFloat() * hopMs)
            if (bpm !in 70f..180f) continue
            val period = 60_000.0 / bpm / hopMs
            val phase = bestPhase(onset, period) ?: continue
            val score = phaseScore(onset, period, phase)
            val current = winner
            if (current == null || score > current.phaseScore) winner = Tempo(bpm, score)
        }
        return winner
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
}

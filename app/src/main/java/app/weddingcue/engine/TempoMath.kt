package app.weddingcue.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.round

enum class TempoRange(val percent: Double, val fineStep: Double) {
    R6(6.0, 0.02),
    R10(10.0, 0.02),
    R16(16.0, 0.05),
    WIDE(50.0, 0.5),
    ;

    fun next(): TempoRange = when (this) {
        R6 -> R10
        R10 -> R16
        R16 -> WIDE
        WIDE -> WIDE
    }
}

data class DeckTempo(
    val rate: Double = 1.0,
    val range: TempoRange = TempoRange.R10,
    val masterTempo: Boolean = true,
    val syncLocked: Boolean = false,
) {
    fun effectiveBpm(fileBpm: Float?): Double? = fileBpm?.let { it * rate }
}

/** Tempo, fader, cue snap, and the sync-lock nudge. Pure, so the tests do not need a player. */
object TempoMath {
    fun matchRate(leaderBpm: Double, leaderRate: Double, followerBpm: Double): Double {
        if (leaderBpm <= 0.0 || followerBpm <= 0.0) return 1.0
        val target = leaderBpm * leaderRate
        val fold = listOf(0.5, 1.0, 2.0).minBy { abs(kotlin.math.ln(target * it / followerBpm)) }
        return target * fold / followerBpm
    }

    /** Step the range until [rate] fits. A rate already inside stays put. */
    fun cover(rate: Double, range: TempoRange): TempoRange {
        var current = range
        val need = abs(rate - 1.0) * 100.0
        while (need > current.percent + 1e-9 && current != TempoRange.WIDE) current = current.next()
        return current
    }

    const val AUTO_SYNC_MAX_PERCENT = 10.0

    /**
     * Rate sync may use. Auto sync stays within 10% and never leaves [range].
     * Manual sync stays inside [range]. Null when the match would go past that.
     */
    fun syncRate(matched: Double, range: TempoRange, autoSync: Boolean): Double? {
        val limit = if (autoSync) minOf(AUTO_SYNC_MAX_PERCENT, range.percent) else range.percent
        if (abs(matched - 1.0) * 100.0 > limit + 1e-6) return null
        return matched
    }

    fun clamp(rate: Double, range: TempoRange): Double {
        val span = range.percent / 100.0
        return rate.coerceIn(1.0 - span, 1.0 + span)
    }

    fun camelotSemitones(rate: Double): Int {
        if (rate <= 0.0) return 0
        return round(12.0 * log2(rate)).toInt()
    }

    /** 14-bit fader. Raw 0 is the bottom, 16383 is the top. Pioneer default: top is slower. */
    fun faderNormalized(msb: Int, lsb: Int, invert: Boolean): Double {
        val combined = ((msb and 0x7F) shl 7) or (lsb and 0x7F)
        val unit = combined / 16383.0 * 2.0 - 1.0
        return if (invert) -unit else unit
    }

    fun rateFromFader(normalized: Double, range: TempoRange): Double =
        clamp(1.0 + normalized.coerceIn(-1.0, 1.0) * (range.percent / 100.0), range)

    fun faderFromRate(rate: Double, range: TempoRange): Double {
        val span = range.percent / 100.0
        if (span <= 0.0) return 0.0
        return ((rate - 1.0) / span).coerceIn(-1.0, 1.0)
    }

    /**
     * While waiting, the fader is ignored until it reaches the current rate
     * or comes within 0.5 percentage points.
     */
    fun faderCaughtUp(fader: Double, current: Double, range: TempoRange, waiting: Boolean): Boolean {
        if (!waiting) return true
        return abs(fader - current) * range.percent <= 0.5
    }

    /** True when the playhead's speed is within 0.5% of [targetRate]. */
    fun rateHeard(elapsedMs: Long, positionDeltaMs: Long, targetRate: Double): Boolean {
        if (elapsedMs < 80L || targetRate <= 0.0) return false
        val observed = positionDeltaMs.toDouble() / elapsedMs.toDouble()
        return abs(observed - targetRate) <= 0.005 * targetRate
    }

    fun rateWaitExpired(startedAtMs: Long, nowMs: Long): Boolean = nowMs - startedAtMs >= 1_000L

    fun shouldApply(lastAppliedAtMs: Long, nowMs: Long, lastRate: Double, nextRate: Double): Boolean {
        if (abs(nextRate - lastRate) < 0.0001) return false
        return nowMs - lastAppliedAtMs >= 100L
    }

    fun snapToBeat(positionMs: Long, firstBeatMs: Long, bpm: Float): Long {
        if (bpm <= 0f) return positionMs
        val period = 60_000.0 / bpm
        val k = round((positionMs - firstBeatMs) / period)
        return round(firstBeatMs + k * period).toLong()
    }

    /** Keep the beat fraction of [positionMs] + latency when jumping to [cueMs]. */
    fun phaseHoldTarget(
        cueMs: Long,
        positionMs: Long,
        latencyMs: Long,
        firstBeatMs: Long,
        bpm: Float,
    ): Long {
        if (bpm <= 0f) return cueMs
        val period = 60_000.0 / bpm
        val ahead = positionMs + latencyMs
        val beat = (ahead - firstBeatMs) / period
        val fraction = beat - floor(beat)
        return round(cueMs + fraction * period).toLong()
    }

    /** Both decks stopped: do not wait for a frozen grid line. */
    fun quantizeWait(thisPlaying: Boolean, otherPlaying: Boolean, delayMs: Long): Long {
        if (!thisPlaying && !otherPlaying) return 0L
        return delayMs
    }

    /** Slip in heard milliseconds. Positive means this deck is behind. */
    /** Output-clock error measured at rate 1.00, subtracted from the rated run. */
    fun correctedClockError(raw: Double, baseline: Double): Double = raw - baseline

    fun heardSlipMs(mediaSlipMs: Long, rate: Double): Double {
        val speed = if (rate <= 0.0) 1.0 else rate
        return mediaSlipMs / speed
    }

    /** Middle of three phase readings, so one jumped position does not move the lock. */
    fun median3(a: Double, b: Double, c: Double): Double {
        val low = if (a < b) a else b
        val high = if (a < b) b else a
        return if (c < low) low else if (c > high) high else c
    }

    fun lockMove(slipMs: Double, masterTempo: Boolean): LockMove {
        if (abs(slipMs) > 40.0) return LockMove.Seek
        if (abs(slipMs) <= 4.0) return LockMove.Hold
        var correction = (slipMs / 2000.0).coerceIn(-0.003, 0.003)
        if (masterTempo && abs(correction) < 0.00002) {
            correction = if (correction < 0.0) -0.00002 else 0.00002
        }
        return LockMove.Nudge(correction)
    }

    /**
     * Reaction time of a rate step. [timesMs] is wall time relative to applyTempo.
     * The breakpoint is the 1 ms candidate in [0, horizonMs] whose two fixed-slope
     * lines (free intercepts) have the smallest squared error.
     * A step is valid when the same split, fit with free slopes, stays within 1% of each nominal slope.
     */
    fun fitRateBreakpoint(
        timesMs: DoubleArray,
        positions: DoubleArray,
        beforeSlope: Double,
        afterSlope: Double,
        horizonMs: Int = 3_000,
    ): RateBreakpoint {
        val errors = DoubleArray(horizonMs + 1)
        var bestError = Double.POSITIVE_INFINITY
        for (candidate in 0..horizonMs) {
            errors[candidate] = fixedError(timesMs, positions, candidate.toDouble(), beforeSlope, afterSlope)
            if (errors[candidate] < bestError) bestError = errors[candidate]
        }
        if (bestError.isInfinite()) {
            return RateBreakpoint(Double.NaN, Double.NaN, Double.NaN, false)
        }
        // Samples are 10 ms apart, so every breakpoint between two samples shares one fit.
        // The reported time is the middle of the longest such plateau.
        var runStart = -1
        var bestStart = 0
        var bestEnd = 0
        for (candidate in 0..horizonMs + 1) {
            val inside = candidate <= horizonMs && errors[candidate] <= bestError + 1e-4
            if (inside && runStart < 0) runStart = candidate
            if (!inside && runStart >= 0) {
                val end = candidate - 1
                if (end - runStart > bestEnd - bestStart) {
                    bestStart = runStart
                    bestEnd = end
                }
                runStart = -1
            }
        }
        val before = ArrayList<Int>()
        val after = ArrayList<Int>()
        val tb = (bestStart + bestEnd) / 2.0
        for (index in timesMs.indices) {
            if (timesMs[index] < tb) before += index else after += index
        }
        val slopeBefore = freeSlope(timesMs, positions, before)
        val slopeAfter = freeSlope(timesMs, positions, after)
        val valid = slopeBefore.isFinite() && slopeAfter.isFinite() &&
            abs(slopeBefore - beforeSlope) <= 0.01 * abs(beforeSlope) &&
            abs(slopeAfter - afterSlope) <= 0.01 * abs(afterSlope)
        return RateBreakpoint(tb, slopeBefore, slopeAfter, valid)
    }

    private fun fixedError(
        timesMs: DoubleArray,
        positions: DoubleArray,
        tb: Double,
        beforeSlope: Double,
        afterSlope: Double,
    ): Double {
        var beforeCount = 0
        var afterCount = 0
        var beforeResidual = 0.0
        var afterResidual = 0.0
        for (index in timesMs.indices) {
            val time = timesMs[index]
            val residual = positions[index] - (if (time < tb) beforeSlope else afterSlope) * time
            if (time < tb) {
                beforeCount++
                beforeResidual += residual
            } else {
                afterCount++
                afterResidual += residual
            }
        }
        if (beforeCount < 2 || afterCount < 2) return Double.POSITIVE_INFINITY
        val beforeIntercept = beforeResidual / beforeCount
        val afterIntercept = afterResidual / afterCount
        var error = 0.0
        for (index in timesMs.indices) {
            val time = timesMs[index]
            val predicted = if (time < tb) beforeSlope * time + beforeIntercept else afterSlope * time + afterIntercept
            val delta = positions[index] - predicted
            error += delta * delta
        }
        return error
    }

    private fun freeSlope(timesMs: DoubleArray, positions: DoubleArray, indexes: List<Int>): Double {
        val count = indexes.size
        if (count < 2) return Double.NaN
        var sumT = 0.0
        var sumP = 0.0
        var sumTT = 0.0
        var sumTP = 0.0
        for (index in indexes) {
            val time = timesMs[index]
            val position = positions[index]
            sumT += time
            sumP += position
            sumTT += time * time
            sumTP += time * position
        }
        val n = count.toDouble()
        val denom = n * sumTT - sumT * sumT
        if (denom == 0.0) return Double.NaN
        return (n * sumTP - sumT * sumP) / denom
    }
}

data class RateBreakpoint(
    val reactionMs: Double,
    val slopeBefore: Double,
    val slopeAfter: Double,
    val valid: Boolean,
)

sealed interface LockMove {
    data object Hold : LockMove
    data object Seek : LockMove
    data class Nudge(val factor: Double) : LockMove
}

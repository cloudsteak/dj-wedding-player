package app.weddingcue.engine

import kotlin.math.roundToLong

/**
 * Beat alignment moves the playhead only. Tempo is not a result and is never changed.
 */
object SyncMath {
    fun periodMs(bpm: Float): Double = 60_000.0 / bpm.toDouble()

    fun positiveMod(value: Double, period: Double): Double {
        if (period <= 0.0) return 0.0
        var mod = value % period
        if (mod < 0.0) mod += period
        return mod
    }

    fun alignedPositionMs(
        thisPositionMs: Long,
        thisFirstBeatMs: Long,
        thisBpm: Float,
        otherPositionMs: Long,
        otherFirstBeatMs: Long,
        otherBpm: Float,
        thisDurationMs: Long,
    ): Long {
        if (thisBpm <= 0f || otherBpm <= 0f) return thisPositionMs
        val thisPeriod = periodMs(thisBpm)
        val otherPeriod = periodMs(otherBpm)
        val otherPhase = positiveMod(otherPositionMs - otherFirstBeatMs.toDouble(), otherPeriod)
        val thisPhase = positiveMod(thisPositionMs - thisFirstBeatMs.toDouble(), thisPeriod)
        val targetPhase = otherPhase / otherPeriod * thisPeriod
        var delta = targetPhase - thisPhase
        if (delta > thisPeriod / 2.0) delta -= thisPeriod
        if (delta < -thisPeriod / 2.0) delta += thisPeriod
        val duration = thisDurationMs.coerceAtLeast(0L)
        return (thisPositionMs + delta.roundToLong()).coerceIn(0L, duration)
    }

    /**
     * Delay until the other deck's next beat. Returns 0 when that beat would
     * land after the other deck ends, so the start is never later than the end.
     */
    fun millisUntilNextBeat(
        positionMs: Long,
        firstBeatMs: Long,
        bpm: Float,
        remainingMs: Long,
    ): Long {
        if (bpm <= 0f) return 0L
        val period = periodMs(bpm)
        val phase = positiveMod(positionMs - firstBeatMs.toDouble(), period)
        val until = if (phase < 1.0) 0.0 else period - phase
        if (until >= remainingMs.toDouble()) return 0L
        return until.roundToLong()
    }
}

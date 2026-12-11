package app.weddingcue.engine

import kotlin.math.roundToLong

/**
 * Beat alignment is a media-time jump. The beat fraction uses the file grid.
 * Heard milliseconds are file milliseconds divided by the deck rate
 * ([TempoMath.heardSlipMs]). SyncMath does not change the tempo.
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
        val period = thisPeriod.roundToLong().coerceAtLeast(1L)
        var target = thisPositionMs + delta.roundToLong()
        // A backward jump before 0 is the same beat one period later. Clamping to 0
        // would leave the kick where it was, so the gallop stays.
        if (target < 0L) target += period
        if (target > duration) target -= period
        return target.coerceIn(0L, duration)
    }

    /**
     * Signed milliseconds to add to this deck so its beat phase matches the other.
     * Positive means this deck is behind. The result stays within half a beat.
     */
    fun phaseSlipMs(
        thisPositionMs: Long,
        thisFirstBeatMs: Long,
        thisBpm: Float,
        otherPositionMs: Long,
        otherFirstBeatMs: Long,
        otherBpm: Float,
        thisDurationMs: Long,
    ): Long {
        if (thisBpm <= 0f || otherBpm <= 0f) return 0L
        val aligned = alignedPositionMs(
            thisPositionMs,
            thisFirstBeatMs,
            thisBpm,
            otherPositionMs,
            otherFirstBeatMs,
            otherBpm,
            thisDurationMs,
        )
        var slip = aligned - thisPositionMs
        val period = periodMs(thisBpm).roundToLong().coerceAtLeast(1L)
        val half = period / 2L
        if (slip > half) slip -= period
        if (slip < -half) slip += period
        return slip
    }

    /**
     * How long until [positionMs] is on the same beat phase as [referencePositionMs].
     * Zero when it is already there, otherwise at most one beat.
     */
    fun millisUntilSamePhase(
        positionMs: Long,
        firstBeatMs: Long,
        bpm: Float,
        referencePositionMs: Long,
        referenceFirstBeatMs: Long,
        referenceBpm: Float,
    ): Long {
        if (bpm <= 0f || referenceBpm <= 0f) return 0L
        val period = periodMs(bpm)
        val referencePeriod = periodMs(referenceBpm)
        val now = positiveMod(positionMs - firstBeatMs.toDouble(), period)
        val want = positiveMod(
            referencePositionMs - referenceFirstBeatMs.toDouble(),
            referencePeriod,
        ) / referencePeriod * period
        var until = want - now
        if (until < 0.0) until += period
        if (until < 1.0) return 0L
        return until.roundToLong()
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
    ): Long = millisUntilNextGrid(positionMs, firstBeatMs, bpm, remainingMs, beats = 1f)

    /**
     * Delay until the next grid line. [beats] is 1, 1/2, or 1/4.
     * Returns 0 when that line would land after the other deck ends.
     */
    fun millisUntilNextGrid(
        positionMs: Long,
        firstBeatMs: Long,
        bpm: Float,
        remainingMs: Long,
        beats: Float,
    ): Long {
        if (bpm <= 0f || beats <= 0f) return 0L
        val period = periodMs(bpm) * beats.toDouble()
        val phase = positiveMod(positionMs - firstBeatMs.toDouble(), period)
        val until = if (phase < 1.0) 0.0 else period - phase
        if (until >= remainingMs.toDouble()) return 0L
        return until.roundToLong()
    }
}

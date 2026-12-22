package app.weddingcue

import app.weddingcue.engine.LockMove
import app.weddingcue.engine.TempoMath
import app.weddingcue.engine.TempoRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TempoMathTest {
    @Test
    fun medianOfThreeIgnoresOneJumpedReading() {
        assertEquals(4.0, TempoMath.median3(4.0, 22.0, 3.0), 1e-9)
        assertEquals(-5.0, TempoMath.median3(-5.0, -4.0, -20.0), 1e-9)
    }

    @Test
    fun matchRateFoldsHalfAndDouble() {
        assertEquals(128.0 / 124.0, TempoMath.matchRate(128.0, 1.0, 124.0), 1e-9)
        assertEquals(1.0, TempoMath.matchRate(174.0, 1.0, 87.0), 1e-9)
        assertEquals(1.0, TempoMath.matchRate(87.0, 1.0, 174.0), 1e-9)
        assertEquals(1.0, TempoMath.matchRate(128.0, 1.0, 128.0), 1e-9)
        assertEquals(TempoRange.WIDE, TempoMath.cover(1.74, TempoRange.R10))
        assertEquals(TempoRange.R10, TempoMath.cover(128.0 / 124.0, TempoRange.R10))
        assertEquals(1.04, TempoMath.syncRate(1.04, TempoRange.R10, autoSync = true)!!, 1e-9)
        assertNull(TempoMath.syncRate(1.12, TempoRange.R16, autoSync = true))
        assertEquals(1.12, TempoMath.syncRate(1.12, TempoRange.R16, autoSync = false)!!, 1e-9)
        assertNull(TempoMath.syncRate(1.08, TempoRange.R6, autoSync = true))
        assertNull(TempoMath.syncRate(1.20, TempoRange.R10, autoSync = false))
        assertEquals(12, TempoMath.camelotSemitones(2.0))
        assertEquals(84, TempoMath.camelotSemitones(2.0) * 7)
    }

    @Test
    fun faderIsFourteenBitAndWaitsForTakeover() {
        val top = TempoMath.faderNormalized(127, 127, invert = true)
        assertEquals(-1.0, top, 1e-9)
        val mid = TempoMath.faderNormalized(64, 0, invert = false)
        assertTrue(abs(mid) < 0.02)
        val rate = TempoMath.rateFromFader(top, TempoRange.R10)
        assertEquals(0.9, rate, 1e-9)
        val current = TempoMath.faderFromRate(1.0, TempoRange.R10)
        assertFalse(TempoMath.faderCaughtUp(top, current, TempoRange.R10, waiting = true))
        assertTrue(TempoMath.faderCaughtUp(0.0, current, TempoRange.R10, waiting = true))
        assertFalse(TempoMath.rateHeard(50L, 52L, 1.05))
        assertTrue(TempoMath.rateHeard(100L, 105L, 1.05))
        assertTrue(TempoMath.rateWaitExpired(0L, 1_000L))
        assertFalse(TempoMath.shouldApply(0L, 50L, 1.0, 1.05))
        assertTrue(TempoMath.shouldApply(0L, 100L, 1.0, 1.05))
        assertFalse(TempoMath.shouldApply(0L, 200L, 1.0, 1.00005))
    }

    @Test
    fun cuesSnapAndAStoppedPairDoesNotWait() {
        assertEquals(500L, TempoMath.snapToBeat(490L, 0L, 120f))
        assertEquals(0L, TempoMath.quantizeWait(thisPlaying = false, otherPlaying = false, delayMs = 400L))
        assertEquals(400L, TempoMath.quantizeWait(thisPlaying = false, otherPlaying = true, delayMs = 400L))
        val held = TempoMath.phaseHoldTarget(
            cueMs = 1_000L,
            positionMs = 2_100L,
            latencyMs = 50L,
            firstBeatMs = 0L,
            bpm = 120f,
        )
        val period = 500.0
        val fraction = ((2_150.0) % period) / period
        assertEquals(kotlin.math.round(1_000.0 + fraction * period).toLong(), held)
    }

    @Test
    fun correctedClockErrorRemovesTheOutputClock() {
        assertEquals(1.0e-5, TempoMath.correctedClockError(3.92e-5, 2.92e-5), 1e-12)
        assertEquals(-1.0e-5, TempoMath.correctedClockError(-4.96e-5, -3.96e-5), 1e-12)
    }

    @Test
    fun breakpointFindsTheRateStep() {
        val breakMs = 200.0
        val times = ArrayList<Double>()
        val positions = ArrayList<Double>()
        var time = -1_000.0
        while (time <= 3_000.0) {
            val position = if (time < breakMs) time else breakMs + 1.05 * (time - breakMs)
            times += time
            positions += position
            time += 10.0
        }
        val fit = TempoMath.fitRateBreakpoint(times.toDoubleArray(), positions.toDoubleArray(), 1.0, 1.05)
        assertTrue(fit.valid)
        assertEquals(breakMs, fit.reactionMs, 1.0)
        assertEquals(1.0, fit.slopeBefore, 0.01)
        assertEquals(1.05, fit.slopeAfter, 0.01)
        val flat = TempoMath.fitRateBreakpoint(times.toDoubleArray(), times.toDoubleArray(), 1.0, 1.05)
        assertFalse(flat.valid)
    }

    @Test
    fun lockCorrectsASmallSlipAndSeeksALargeOne() {
        assertTrue(TempoMath.lockMove(2.0, masterTempo = true) is LockMove.Hold)
        val nudge = TempoMath.lockMove(10.0, masterTempo = true)
        assertTrue(nudge is LockMove.Nudge)
        assertEquals(0.005.coerceAtMost(0.003), (nudge as LockMove.Nudge).factor, 1e-9)
        assertTrue(TempoMath.lockMove(50.0, masterTempo = false) is LockMove.Seek)
        val tiny = TempoMath.lockMove(4.1, masterTempo = true) as LockMove.Nudge
        assertTrue(abs(tiny.factor) >= 0.00002)
        val sim = LockSimulation()
        sim.run(wallMs = 60_000)
        assertTrue("slip drifted to ${sim.maxAbsSlip}", sim.maxAbsSlip < 5.0)
        sim.seekLeader(80.0)
        sim.run(wallMs = 5_000)
        assertTrue(sim.sought)
        assertTrue("slip after the seek is ${sim.maxAbsSlip}", sim.maxAbsSlip < 5.0)
    }
}

/** 120 vs 126 with a 2.4e-5 vinyl speed error on the follower. */
private class LockSimulation {
    private val leaderBpm = 120.0
    private val followerBpm = 126.0
    private var leaderMedia = 0.0
    private var followerMedia = 0.0
    private var baseRate = TempoMath.matchRate(leaderBpm, 1.0, followerBpm)
    private var rate = baseRate
    private var nudgeLeft = 0
    private var sinceMeasure = 0
    var maxAbsSlip = 0.0
    var sought = false

    fun seekLeader(deltaMs: Double) {
        leaderMedia += deltaMs
        sought = false
        maxAbsSlip = 0.0
    }

    fun run(wallMs: Int) {
        repeat(wallMs) {
            leaderMedia += 1.0
            followerMedia += rate * (1.0 + 2.4e-5)
            sinceMeasure++
            if (nudgeLeft > 0) {
                nudgeLeft--
                if (nudgeLeft == 0) rate = baseRate
            } else if (sinceMeasure >= 500) {
                sinceMeasure = 0
                val slip = slipMs()
                when (val move = TempoMath.lockMove(slip, masterTempo = false)) {
                    LockMove.Hold -> Unit
                    LockMove.Seek -> {
                        followerMedia += slip * baseRate
                        sought = true
                    }
                    is LockMove.Nudge -> {
                        rate = baseRate * (1.0 + move.factor)
                        nudgeLeft = 2_000
                    }
                }
                maxAbsSlip = maxOf(maxAbsSlip, abs(slipMs()))
            }
        }
    }

    private fun slipMs(): Double {
        val leaderPeriod = 60_000.0 / leaderBpm
        val followerPeriod = 60_000.0 / followerBpm
        val leaderPhase = positive(leaderMedia, leaderPeriod) / leaderPeriod
        val followerPhase = positive(followerMedia, followerPeriod) / followerPeriod
        var delta = leaderPhase - followerPhase
        if (delta > 0.5) delta -= 1.0
        if (delta < -0.5) delta += 1.0
        return delta * (60_000.0 / (followerBpm * baseRate))
    }

    private fun positive(value: Double, period: Double): Double {
        val mod = value % period
        return if (mod < 0.0) mod + period else mod
    }
}

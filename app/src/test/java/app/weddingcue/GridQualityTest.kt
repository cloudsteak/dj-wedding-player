package app.weddingcue

import app.weddingcue.engine.EditableGrid
import app.weddingcue.engine.GridEdit
import app.weddingcue.engine.GridQuality
import app.weddingcue.engine.StoredGrid
import app.weddingcue.engine.SyncPolicy
import app.weddingcue.engine.mergeAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToLong

class GridQualityTest {
    @Test(timeout = 300_000)
    fun downbeatFollowsTheLouderBarStart() {
        for ((bpm, firstSec) in TEMPOS) {
            for (phase in 0..3) {
                val pcm = SyntheticKickTrack.synth(
                    bpm = bpm,
                    firstBeatSec = firstSec,
                    durationSec = 45.0,
                    barAccentDb = 12.0,
                    barAccentPhase = phase,
                    bassGate = false,
                )
                val bands = SyntheticKickTrack.bands(pcm)
                val (index, confident) = GridQuality.downbeat(
                    bands.bass,
                    bands.low,
                    bands.mid,
                    bands.high,
                    bands.hopMs,
                    bpm.toFloat(),
                    (firstSec * 1000.0).roundToLong(),
                )
                assertEquals("bpm=$bpm phase=$phase", phase, index)
                assertTrue("bpm=$bpm phase=$phase should be confident", confident)
            }
        }
    }

    @Test(timeout = 300_000)
    fun constantTemposAreStableAndADriftIsNot() {
        for ((bpm, firstSec) in TEMPOS) {
            val pcm = SyntheticKickTrack.synth(bpm, firstSec)
            val (bass, hopMs) = SyntheticKickTrack.bassEnvelope(pcm)
            val grid = app.weddingcue.engine.BeatGrid.detect(bass, hopMs)
            assertTrue("constant $bpm produced no grid", grid != null)
            assertTrue("constant $bpm should be tempo-stable", grid!!.tempoStable)
        }
        val drifting = SyntheticKickTrack.synthDrifting(118.0, 124.0, 0.4)
        val (bass, hopMs) = SyntheticKickTrack.bassEnvelope(drifting)
        val grid = app.weddingcue.engine.BeatGrid.detect(bass, hopMs)
        assertTrue("drifting 118→124 produced no grid", grid != null)
        assertFalse("118→124 over 4 min must be marked unstable", grid!!.tempoStable)
    }

    @Test
    fun manualEditsLandOnTheOldBeatsAndShiftExactly() {
        val grid = EditableGrid(bpm = 120.0, firstBeatMs = 200L, downbeatBeatIndex = 1)
        val doubled = GridEdit.timesTwo(grid)
        assertEquals(240.0, doubled.bpm, 1e-9)
        assertEquals(200L, doubled.firstBeatMs)
        val old = GridEdit.beatTimes(grid, 16)
        val doubledTimes = GridEdit.beatTimes(doubled, 32)
        val onOld = doubledTimes.count { time -> old.any { abs(it - time) <= 1L } }
        assertEquals(16, onOld)

        val halved = GridEdit.half(doubled)
        assertEquals(120.0, halved.bpm, 1e-9)
        val shifted = GridEdit.shift(grid, 10L)
        assertEquals(210L, shifted.firstBeatMs)
        val back = GridEdit.shift(shifted, -10L)
        assertEquals(200L, back.firstBeatMs)
        val wrapped = GridEdit.shift(grid, -600L)
        assertEquals(100L, wrapped.firstBeatMs)

        val here = GridEdit.downbeatHere(grid, 200L + 5L * 500L)
        assertEquals(1, here.downbeatBeatIndex)
        assertEquals(118.13, GridEdit.setBpm(grid, 118.126).bpm, 1e-9)
        assertEquals(118.12, GridEdit.setBpm(grid, 118.124).bpm, 1e-9)
    }

    @Test
    fun lockedGridSurvivesReanalysisAndUnstableTempoDoesNotHoldSync() {
        val stored = StoredGrid(140.25f, 420L, 2, true, false)
        val measured = StoredGrid(128f, 10L, 0, true, true)
        val kept = mergeAnalysis(locked = true, stored, measured)
        assertEquals(stored, kept)
        assertEquals(measured, mergeAnalysis(locked = false, stored, measured))
        assertEquals(stored, mergeAnalysis(locked = true, stored, measured = null))
        assertEquals(null, mergeAnalysis(locked = false, stored, measured = null))
        assertFalse(SyncPolicy.holdLock(tempoStable = false))
        assertTrue(SyncPolicy.holdLock(tempoStable = true))
    }

    private companion object {
        val TEMPOS = listOf(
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

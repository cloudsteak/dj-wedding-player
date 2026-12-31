package app.weddingcue

import app.weddingcue.engine.AutoplayPlanner
import app.weddingcue.engine.BeatGrid
import app.weddingcue.engine.CuePoints
import app.weddingcue.engine.EqCurve
import app.weddingcue.engine.LoudestWindow
import app.weddingcue.engine.MixMath
import app.weddingcue.engine.SyncMath
import app.weddingcue.midi.Flx2Decoder
import app.weddingcue.midi.MidiAction
import app.weddingcue.model.CrossfaderCurve
import app.weddingcue.model.DeckId
import app.weddingcue.model.EqBand
import app.weddingcue.model.keySortIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRulesTest {
    @Test
    fun overlapIsZeroToThirtyAndDefaultsToEight() {
        assertEquals(8, MixMath.DEFAULT_OVERLAP)
        assertEquals(0, MixMath.clampOverlap(-4))
        assertEquals(0, MixMath.clampOverlap(0))
        assertEquals(8, MixMath.clampOverlap(8))
        assertEquals(30, MixMath.clampOverlap(30))
        assertEquals(30, MixMath.clampOverlap(80))
    }

    @Test
    fun cuesStopAtEight() {
        assertTrue(MixMath.canAddCue(0))
        assertTrue(MixMath.canAddCue(7))
        assertFalse(MixMath.canAddCue(8))
        assertEquals(0, MixMath.nextFreeSlot(emptySet()))
        assertEquals(3, MixMath.nextFreeSlot(setOf(0, 1, 2)))
        assertNull(MixMath.nextFreeSlot((0 until 8).toSet()))
    }

    @Test
    fun crossfaderKeepsBothDecksFullInTheMiddle() {
        for (curve in CrossfaderCurve.entries) {
            assertEquals(1f, MixMath.crossfadeGain(true, 0f, curve), 0.001f)
            assertEquals(0f, MixMath.crossfadeGain(false, 0f, curve), 0.001f)
            assertEquals(1f, MixMath.crossfadeGain(true, 0.5f, curve), 0.001f)
            assertEquals(1f, MixMath.crossfadeGain(false, 0.5f, curve), 0.001f)
            assertEquals(0f, MixMath.crossfadeGain(true, 1f, curve), 0.001f)
            assertEquals(1f, MixMath.crossfadeGain(false, 1f, curve), 0.001f)
        }
        assertEquals(CrossfaderCurve.SLOW_FADE, CrossfaderCurve.fromStored(null))
        assertEquals(CrossfaderCurve.FAST_CUT, CrossfaderCurve.fromStored("FAST_CUT"))
    }

    @Test
    fun manualPlayOpensACrossfaderParkedOnTheEmptyDeck() {
        val curve = CrossfaderCurve.SLOW_FADE
        assertTrue(MixMath.manualPlayNeedsOpenCrossfader(true, 1f, curve, otherLoaded = false, otherPlaying = false))
        assertTrue(MixMath.manualPlayNeedsOpenCrossfader(true, 0.98f, curve, otherLoaded = false, otherPlaying = false))
        assertTrue(MixMath.manualPlayNeedsOpenCrossfader(false, 0f, curve, otherLoaded = false, otherPlaying = false))
        assertFalse(MixMath.manualPlayNeedsOpenCrossfader(true, 0.5f, curve, otherLoaded = false, otherPlaying = false))
        assertFalse(MixMath.manualPlayNeedsOpenCrossfader(true, 0f, curve, otherLoaded = false, otherPlaying = false))
        assertFalse(MixMath.manualPlayNeedsOpenCrossfader(true, 1f, curve, otherLoaded = true, otherPlaying = false))
        assertFalse(MixMath.manualPlayNeedsOpenCrossfader(true, 1f, curve, otherLoaded = false, otherPlaying = true))
    }

    @Test
    fun syncMovesPositionAndMatchRateChangesTempo() {
        val stayed = SyncMath.alignedPositionMs(
            thisPositionMs = 1_000,
            thisFirstBeatMs = 0,
            thisBpm = 120f,
            otherPositionMs = 1_000,
            otherFirstBeatMs = 0,
            otherBpm = 120f,
            thisDurationMs = 180_000,
        )
        assertEquals(1_000L, stayed)

        val moved = SyncMath.alignedPositionMs(
            thisPositionMs = 1_000,
            thisFirstBeatMs = 0,
            thisBpm = 100f,
            otherPositionMs = 1_200,
            otherFirstBeatMs = 0,
            otherBpm = 128f,
            thisDurationMs = 180_000,
        )
        assertTrue(moved in 0L..180_000L)
        assertEquals(128.0 / 100.0, app.weddingcue.engine.TempoMath.matchRate(128.0, 1.0, 100.0), 1e-9)
    }

    @Test
    fun syncAtTheStartJumpsForwardOntoTheSameKick() {
        val moved = SyncMath.alignedPositionMs(
            thisPositionMs = 0,
            thisFirstBeatMs = 400,
            thisBpm = 120f,
            otherPositionMs = 2_800,
            otherFirstBeatMs = 400,
            otherBpm = 120f,
            thisDurationMs = 180_000,
        )
        assertEquals(300L, moved)
        val kick = 400.0
        val period = 500.0
        val otherPhase = SyncMath.positiveMod(2_800.0 - kick, period)
        val thisPhase = SyncMath.positiveMod(moved.toDouble() - kick, period)
        assertEquals(otherPhase, thisPhase, 1.0)
    }

    @Test
    fun beatGridFindsTheFirstKickAndIgnoresAnEarlyClick() {
        val hop = 5f
        val periodMs = 500f
        val firstKickMs = 400
        val samples = (20_000f / hop).toInt()
        val bass = FloatArray(samples) { 0.02f }
        val click = (80f / hop).toInt()
        bass[click] = 1f
        var at = firstKickMs.toFloat()
        while (at < 20_000f) {
            val index = (at / hop).toInt()
            if (index in bass.indices) bass[index] = 1f
            at += periodMs
        }
        val beat = BeatGrid.detect(bass, hop)
        assertTrue(beat != null)
        assertEquals(120f, beat!!.bpm, 0.6f)
        assertTrue(kotlin.math.abs(beat.firstBeatMs - 400L) <= 15L)
        val aligned = SyncMath.alignedPositionMs(
            thisPositionMs = 0,
            thisFirstBeatMs = beat.firstBeatMs,
            thisBpm = beat.bpm,
            otherPositionMs = 3_200,
            otherFirstBeatMs = beat.firstBeatMs,
            otherBpm = beat.bpm,
            thisDurationMs = 20_000,
        )
        val truePeriod = 500.0
        val otherPhase = SyncMath.positiveMod(3_200.0 - firstKickMs, truePeriod)
        val thisPhase = SyncMath.positiveMod(aligned.toDouble() - firstKickMs, truePeriod)
        val error = kotlin.math.abs(thisPhase - otherPhase)
        assertTrue(minOf(error, truePeriod - error) < 20.0)
    }

    @Test
    fun samePhaseWaitIsAtMostOneBeat() {
        assertEquals(
            0L,
            SyncMath.millisUntilSamePhase(1_000, 0, 120f, 1_000, 0, 120f),
        )
        assertEquals(
            400L,
            SyncMath.millisUntilSamePhase(100, 0, 120f, 0, 0, 120f),
        )
        assertEquals(
            200L,
            SyncMath.millisUntilSamePhase(400, 0, 120f, 100, 0, 120f),
        )
        assertEquals(
            100L,
            SyncMath.phaseSlipMs(0, 0, 120f, 100, 0, 120f, 180_000),
        )
        assertEquals(
            -100L,
            SyncMath.phaseSlipMs(100, 0, 120f, 0, 0, 120f, 180_000),
        )
    }

    @Test
    fun syncStartIsNeverLaterThanTheOtherTrackEnd() {
        val period = SyncMath.periodMs(60f)
        assertEquals(1_000.0, period, 0.1)
        assertEquals(
            0L,
            SyncMath.millisUntilNextBeat(
                positionMs = 950,
                firstBeatMs = 0,
                bpm = 60f,
                remainingMs = 20,
            ),
        )
        assertEquals(400L, SyncMath.millisUntilNextGrid(100, 0, 120f, 10_000, beats = 1f))
        assertEquals(150L, SyncMath.millisUntilNextGrid(100, 0, 120f, 10_000, beats = 0.5f))
        assertEquals(25L, SyncMath.millisUntilNextGrid(100, 0, 120f, 10_000, beats = 0.25f))
        assertEquals(
            0L,
            SyncMath.millisUntilNextBeat(
                positionMs = 0,
                firstBeatMs = 0,
                bpm = 120f,
                remainingMs = 10_000,
            ),
        )
    }

    @Test
    fun autoplaySkipsUnavailableAndStopsAtTheEnd() {
        val flags = listOf(false, true, false, true)
        assertEquals(1, AutoplayPlanner.firstPlayable(flags))
        assertEquals(3, AutoplayPlanner.nextPlayable(flags, after = 1))
        assertNull(AutoplayPlanner.nextPlayable(flags, after = 3))
        assertEquals(1, AutoplayPlanner.nextPlayable(flags, after = 3, loop = true))
        assertNull(AutoplayPlanner.firstPlayable(listOf(false, false)))
        assertNull(AutoplayPlanner.nextPlayable(listOf(false, false), after = 0, loop = true))
    }

    @Test
    fun overlapZeroDoesNotPreloadAMix() {
        assertFalse(AutoplayPlanner.shouldPreload(remainingMs = 500, overlapSec = 0))
        assertFalse(AutoplayPlanner.shouldBeginMix(remainingMs = 0, overlapSec = 0))
        assertTrue(AutoplayPlanner.shouldBeginMix(remainingMs = 8_000, overlapSec = 8))
        assertFalse(AutoplayPlanner.shouldBeginMix(remainingMs = 9_000, overlapSec = 8))
        assertTrue(AutoplayPlanner.shouldPreload(remainingMs = 23_000, overlapSec = 8))
        assertFalse(AutoplayPlanner.shouldPreload(remainingMs = 23_001, overlapSec = 8))
        assertEquals(15_000L, AutoplayPlanner.PRELOAD_LEAD_MS)
    }

    @Test
    fun pitchWheelAndUnmappedPadsDoNothing() {
        val decoder = Flx2Decoder()
        assertTrue(decoder.decode(0xE0, 0x00, 0x40).isEmpty())
        assertTrue(decoder.decode(0x97, 0x10, 0x7F).isEmpty())
        assertTrue(decoder.decode(0xB0, 0x00, 64).isEmpty())
        val tempo = decoder.decode(0xB0, 0x20, 0).filterIsInstance<MidiAction.Tempo>().single()
        assertEquals(DeckId.A, tempo.deck)
        val waiting = Flx2Decoder()
        waiting.decode(0xB1, 0x00, 10)
        val expired = waiting.expireTempo().filterIsInstance<MidiAction.Tempo>().single()
        assertEquals(DeckId.B, expired.deck)
    }

    @Test
    fun flx2TransportSeekAndCrossfader() {
        val decoder = Flx2Decoder()
        assertEquals(listOf(MidiAction.PlayPause(DeckId.A)), decoder.decode(0x90, 0x0B, 0x7F))
        assertEquals(listOf(MidiAction.PlayPause(DeckId.B)), decoder.decode(0x91, 0x0B, 0x7F))
        assertEquals(listOf(MidiAction.Sync(DeckId.A)), decoder.decode(0x90, 0x2A, 0x7F))
        assertEquals(listOf(MidiAction.Jog(DeckId.A, 2)), decoder.decode(0xB0, 0x22, 0x42))

        decoder.decode(0xB6, 0x1F, 0x7F)
        val cross = decoder.decode(0xB6, 0x3F, 0x7F).filterIsInstance<MidiAction.Crossfader>().single()
        assertEquals(1f, cross.value, 0.01f)

        decoder.decode(0x90, 0x3F, 0x7F)
        assertEquals(
            listOf(MidiAction.Cue(DeckId.A, 0, shift = true)),
            decoder.decode(0x97, 0x00, 0x7F),
        )
        assertEquals(listOf(MidiAction.TransportCue(DeckId.A, down = true)), decoder.decode(0x90, 0x0C, 0x7F))
        assertEquals(listOf(MidiAction.TransportCue(DeckId.B, down = true)), decoder.decode(0x91, 0x0C, 0x7F))
        assertEquals(listOf(MidiAction.TransportCue(DeckId.A, down = false)), decoder.decode(0x80, 0x0C, 0x00))
        assertEquals(listOf(MidiAction.TransportCue(DeckId.B, down = false)), decoder.decode(0x91, 0x0C, 0x00))
    }

    @Test
    fun transportCuePress() {
        assertEquals(CuePoints.Press.ReturnAndPause, CuePoints.onPress(playing = true))
        assertEquals(CuePoints.Press.Set, CuePoints.onPress(playing = false))
        assertFalse(CuePoints.storesOnShortRelease(positionMs = 40, cueMs = 0))
        assertTrue(CuePoints.storesOnShortRelease(positionMs = 10_000, cueMs = 0))
        assertTrue(CuePoints.HOLD_MS <= 250L)
    }

    @Test
    fun keySortPutsCamelotInWheelOrder() {
        assertTrue(keySortIndex("Am") < keySortIndex("Em"))
        assertTrue(keySortIndex("C") < keySortIndex("G"))
        assertTrue(keySortIndex(null) > keySortIndex("Am"))
    }

    @Test
    fun eqRangeIsPlusSixAndIsolatorReachesSilence() {
        assertEquals(0f, EqCurve.db(0f), 0.001f)
        assertEquals(6f, EqCurve.db(1f), 0.001f)
        assertEquals(-26f, EqCurve.db(-1f), 0.001f)
        assertEquals(1f, EqCurve.isolatorGain(0f), 0.001f)
        assertEquals(0f, EqCurve.isolatorGain(-1f), 0.001f)
        assertTrue(EqCurve.isolatorGain(1f) > 1.9f)
    }

    @Test
    fun flx2EqIsBipolarAroundCenter() {
        val decoder = Flx2Decoder()
        val center = decoder.decode(0xB0, 0x07, 64).filterIsInstance<MidiAction.Eq>().single()
        assertEquals(EqBand.HI, center.band)
        assertEquals(0f, center.value, 0.05f)
    }

    @Test
    fun gainKnobIsUnityInTheMiddle() {
        assertEquals(1f, MixMath.knobToLinear(0.5f), 0.02f)
        assertTrue(MixMath.knobToLinear(0f) < 1f)
        assertTrue(MixMath.knobToLinear(1f) > 1f)
        assertEquals(0.5f, MixMath.linearToKnob(1f), 0.02f)
    }

    @Test
    fun autoGainStaysInsideTheSafeRange() {
        assertEquals(1f, MixMath.autoGainLinear(0f), 0.001f)
        val quiet = MixMath.autoGainLinear(0.01f)
        val hot = MixMath.autoGainLinear(0.5f)
        assertTrue(quiet > hot)
        assertTrue(quiet in 0.25f..4f)
        assertTrue(hot in 0.25f..4f)
        assertTrue(MixMath.autoGainLinear(0.2f, -6) > MixMath.autoGainLinear(0.2f, -12))
        assertEquals(-6, MixMath.clampAutoGainDb(4))
        assertEquals(-18, MixMath.clampAutoGainDb(-20))
        assertEquals(-12, MixMath.DEFAULT_AUTO_GAIN_DB)
        assertTrue(MixMath.autoGainLinear(0.4f) < 1f)
        val window = LoudestWindow(4)
        repeat(4) { window.push(0.1f) }
        repeat(4) { window.push(0.5f) }
        assertEquals(0.5f, window.finish(), 0.001f)
        val quietThenLoud = MixMath.autoGainLinear(0.5f)
        val wholeSongWouldBoost = MixMath.autoGainLinear(0.2f)
        assertTrue(quietThenLoud < wholeSongWouldBoost)
        val target = MixMath.autoGainLinear(0.25f)
        val matched = 0.25f * target
        assertTrue(matched > 0.2f)
    }

    @Test
    fun peakAwareTrimCapsBoostAndProtectsHotTracks() {
        val quietPeak = 0.20f
        val quietLoudness = MixMath.autoGainLinear(0.20f)
        val quiet = MixMath.peakAwareTrim(quietLoudness, quietPeak, autoGainOn = true)
        assertTrue(quietLoudness > 1f)
        assertEquals(quietLoudness, quiet.trim, 0.0001f)
        assertFalse(quiet.peakCapped)
        assertTrue(quietPeak * quiet.trim <= MixMath.PEAK_CEILING + 1e-5f)

        val capped = MixMath.peakAwareTrim(2.0f, 0.50f, autoGainOn = true)
        assertEquals(MixMath.PEAK_CEILING / 0.50f, capped.trim, 0.0001f)
        assertTrue(capped.peakCapped)
        assertTrue(0.50f * capped.trim <= MixMath.PEAK_CEILING + 1e-5f)

        val hot = MixMath.peakAwareTrim(1.30f, 1.43f, autoGainOn = true)
        assertTrue(1.43f * hot.trim <= 1.0f)
        assertEquals(MixMath.PEAK_NO_CLIP / 1.43f, hot.trim, 0.0001f)
        assertTrue(hot.trim < 1f)

        val hotUnity = MixMath.peakAwareTrim(1.0f, 1.43f, autoGainOn = true)
        assertTrue(1.43f * hotUnity.trim <= 1.0f)
        assertEquals(MixMath.PEAK_NO_CLIP / 1.43f, hotUnity.trim, 0.0001f)

        val slightOver = MixMath.peakAwareTrim(1.0f, 1.0006f, autoGainOn = true)
        assertTrue(1.0006f * slightOver.trim <= 1.0f)
        assertEquals(MixMath.PEAK_NO_CLIP / 1.0006f, slightOver.trim, 0.0001f)

        val missing = MixMath.peakAwareTrim(1.30f, null, autoGainOn = true)
        assertEquals(1.0f, missing.trim, 0.0001f)
        assertTrue(missing.peakCapped)
        val missingCut = MixMath.peakAwareTrim(0.80f, null, autoGainOn = true)
        assertEquals(0.80f, missingCut.trim, 0.0001f)

        val off = MixMath.peakAwareTrim(1.30f, 1.43f, autoGainOn = false)
        assertEquals(1.0f, off.trim, 0.0001f)
        assertFalse(off.peakCapped)

        val silence = MixMath.peakAwareTrim(1.50f, 0f, autoGainOn = true)
        assertEquals(1.50f, silence.trim, 0.0001f)
        assertFalse(silence.peakCapped)

        val nanPeak = MixMath.peakAwareTrim(1.40f, Float.NaN, autoGainOn = true)
        assertEquals(1.0f, nanPeak.trim, 0.0001f)
        val negPeak = MixMath.peakAwareTrim(1.40f, -0.2f, autoGainOn = true)
        assertEquals(1.0f, negPeak.trim, 0.0001f)
        val nanTrim = MixMath.peakAwareTrim(Float.NaN, 0.5f, autoGainOn = true)
        assertEquals(1.0f, nanTrim.trim, 0.0001f)
        val negTrim = MixMath.peakAwareTrim(-1f, 0.5f, autoGainOn = true)
        assertEquals(1.0f, negTrim.trim, 0.0001f)
    }

    @Test
    fun meterPositionIsLinearInDecibels() {
        assertEquals(1f, MixMath.meterPosition(0f), 0.0001f)
        assertEquals(0f, MixMath.meterPosition(-48f), 0.0001f)
        assertEquals(0.5f, MixMath.meterPosition(-24f), 0.0001f)
        assertEquals(0f, MixMath.meterFromAmplitude(0f), 0.0001f)
        assertEquals(1f, MixMath.meterFromAmplitude(1f), 0.0001f)
    }

    @Test
    fun playlistAndQueueOverlapUseTheSameLimits() {
        assertEquals(MixMath.DEFAULT_OVERLAP, MixMath.clampOverlap(8))
        assertEquals(0, MixMath.clampOverlap(-1))
        assertEquals(30, MixMath.clampOverlap(31))
        assertEquals(0.75f, MixMath.DEFAULT_MASTER, 0.001f)
    }
}

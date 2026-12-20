package app.weddingcue

import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.weddingcue.engine.TempoProbe
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * T-TEMPO-2, T-TEMPO-3 and T-TEMPO-5. Each method logs under TEMPO2, TEMPO3 or TEMPO5.
 * T-TEMPO-3 and T-TEMPO-5 measure for ten minutes. The JUnit limit is twenty minutes,
 * so writing the tone and stopping the players fit around that measurement.
 * Player calls run on the main looper inside TempoProbe. This thread only waits.
 * The tone file is generated into targetContext.cacheDir. This test does not read androidTest assets.
 * DeckPlayer does not request audio focus. The package is whatever targetContext is
 * (app.weddingcue.debug for the debug test).
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class TempoProbeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test(timeout = 600_000)
    fun tempo2Sonic() {
        TempoProbe.measureTempo2(context, audioTrack = false)
    }

    @Test(timeout = 600_000)
    fun tempo2AudioTrack() {
        val result = TempoProbe.measureTempo2(context, audioTrack = true)
        assertTrue(
            "valid ${result.validSteps} median ${result.medianMs} ms",
            result.validSteps > 0 && result.medianMs <= 300.0,
        )
    }

    @Test(timeout = 1_500_000)
    fun tempo3Vinyl() {
        val result = TempoProbe.measureTempo3(context, masterTempo = false)
        assertTrue(
            "corrected ${result.endError} raw ${result.rawError} baseline ${result.baselineError}",
            abs(result.endError) <= 3e-5,
        )
    }

    @Test(timeout = 1_500_000)
    fun tempo3MasterTempo() {
        val result = TempoProbe.measureTempo3(context, masterTempo = true, audioTrack = false)
        assertTrue(
            "corrected ${result.endError} raw ${result.rawError} baseline ${result.baselineError}",
            abs(result.endError) <= 1e-5,
        )
    }

    @Test(timeout = 1_500_000)
    fun tempo3VinylAudioTrack() {
        val result = TempoProbe.measureTempo3(context, masterTempo = false, audioTrack = true)
        assertTrue(
            "corrected ${result.endError} raw ${result.rawError} baseline ${result.baselineError}",
            abs(result.endError) <= 3e-5,
        )
    }

    @Test(timeout = 1_500_000)
    fun tempo3MasterTempoAudioTrack() {
        val result = TempoProbe.measureTempo3(context, masterTempo = true, audioTrack = true)
        assertTrue(
            "corrected ${result.endError} raw ${result.rawError} baseline ${result.baselineError}",
            abs(result.endError) <= 1e-5,
        )
    }

    @Test(timeout = 1_200_000)
    fun tempo5() {
        val result = TempoProbe.measureTempo5(context)
        assertTrue("lock-in ${result.lockInSec} s", result.lockInSec in 0.0..5.0)
        assertTrue("max ${result.maxAbsMs} ms", result.maxAbsMs <= 10.0)
        assertTrue("trend ${result.trendMsPerMin} ms/min", abs(result.trendMsPerMin) < 1.0)
    }
}

package app.weddingcue

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.weddingcue.engine.DjEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EmergencyLoopTest {
    @Test
    fun injectedFailureKeepsPlayingThenReloadClearsIt() {
        val engine = DjEngine()
        val first = copyAsset("loopclick.wav")
        val second = copyAsset("good.mp3", "good-reload.mp3")
        try {
            assertTrue(engine.created)
            assertTrue("dj_start failed: ${engine.lastError()}", engine.start())
            assertTrue("load failed: ${engine.lastError()}", engine.loadWithAnalysis(0, first.absolutePath, 120f, -1, 0f))
            engine.setGain(0, 1f)
            engine.setFader(0, 1f)
            engine.play(0, true)
            Thread.sleep(9000)
            assertTrue(engine.playing(0))
            Log.i(TAG, "before inject meter=${engine.getMeter(0)} pos=${engine.position(0)}")
            engine.debugInjectReadFailure(0, 9.5)
            // Worker prefetch is about 1 s ahead; wait until the inject is hit.
            val armedDeadline = System.currentTimeMillis() + 8000
            while (!engine.sourceLost(0) && System.currentTimeMillis() < armedDeadline) {
                Thread.sleep(50)
            }
            assertTrue("source lost not reported", engine.sourceLost(0))
            Log.i(TAG, "sourceLost reason=${engine.sourceLostReason(0)}")

            var silentMs = 0
            var maxSilentMs = 0
            var maxMeter = 0f
            var minPos = Double.POSITIVE_INFINITY
            var maxPos = Double.NEGATIVE_INFINITY
            val positions = ArrayList<Double>()
            val end = System.currentTimeMillis() + 30_000
            while (System.currentTimeMillis() < end) {
                val meter = engine.getMeter(0)
                val pos = engine.position(0)
                positions.add(pos)
                if (meter > maxMeter) maxMeter = meter
                if (pos < minPos) minPos = pos
                if (pos > maxPos) maxPos = pos
                if (meter < 0.0005f) {
                    silentMs += 50
                    if (silentMs > maxSilentMs) maxSilentMs = silentMs
                } else {
                    silentMs = 0
                }
                Thread.sleep(50)
            }
            Log.i(TAG, "maxSilentMs=$maxSilentMs maxMeter=$maxMeter minPos=$minPos maxPos=$maxPos playing=${engine.playing(0)} lost=${engine.sourceLost(0)}")
            assertTrue("playback stopped", engine.playing(0))
            assertTrue(engine.sourceLost(0))
            val wraps = positions.zipWithNext().count { it.second + 0.05 < it.first }
            Log.i(TAG, "wraps=$wraps")
            assertTrue("position did not loop", wraps >= 2)
            assertTrue("loop window frozen min=$minPos max=$maxPos", maxPos - minPos > 0.2)
            assertTrue("output silent maxMeter=$maxMeter silentMs=$maxSilentMs", maxMeter > 0.001f && maxSilentMs < 1500)

            val period = estimatePeriodSec(positions, 0.05)
            Log.i(TAG, "loopPeriodSec=$period")
            assertTrue("loop period not measured", period > 0.2)

            engine.seek(0, 0.1)
            engine.setLoop(0, true, 1f)
            assertTrue(engine.sourceLost(0))

            engine.play(0, false)
            engine.unload(0)
            assertTrue("reload failed: ${engine.lastError()}", engine.loadWithAnalysis(0, second.absolutePath, 120f, -1, 0f))
            assertFalse("emergency flag survived reload", engine.sourceLost(0))
            engine.play(0, true)
            Thread.sleep(400)
            assertTrue(engine.playing(0))
            assertFalse(engine.sourceLost(0))
        } finally {
            engine.play(0, false)
            engine.unload(0)
            engine.close()
            first.delete()
            second.delete()
        }
    }

    private fun estimatePeriodSec(positions: List<Double>, dt: Double): Double {
        val wraps = ArrayList<Int>()
        for (i in 1 until positions.size) {
            if (positions[i] + 0.05 < positions[i - 1]) {
                wraps.add(i)
            }
        }
        if (wraps.size < 2) {
            return -1.0
        }
        var sum = 0.0
        for (i in 1 until wraps.size) {
            sum += (wraps[i] - wraps[i - 1]) * dt
        }
        return sum / (wraps.size - 1).toDouble()
    }

    private fun copyAsset(name: String, destName: String = name): File {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dest = File(instrumentation.targetContext.cacheDir, "emerg-$destName")
        instrumentation.context.assets.open(name).use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        }
        return dest
    }

    companion object {
        private const val TAG = "EmergencyLoop"
    }
}

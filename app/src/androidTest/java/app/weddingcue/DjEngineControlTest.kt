package app.weddingcue

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.weddingcue.engine.DjEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DjEngineControlTest {
    @Test
    fun playSyncKeylockAndLoop() {
        val aFile = AndroidTestAssets.copyToCache("loopclick.wav", "control-loopclick.wav")
        val bFile = AndroidTestAssets.copyToCache("good.mp3", "control-good.mp3")
        val engine = DjEngine()
        try {
            assertTrue(engine.start())
            assertTrue(engine.load(0, aFile.absolutePath))
            assertTrue(engine.load(1, bFile.absolutePath))
            engine.setKeylock(0, true)
            engine.setKeylock(1, true)
            engine.play(0, true)
            engine.play(1, true)
            Thread.sleep(800)
            assertTrue(engine.playing(0) && engine.playing(1))
            assertTrue(engine.position(0) > 0.2)
            assertTrue(engine.position(1) > 0.2)

            val slaveBpm = engine.getBpm(1).let { if (it <= 0f) 1f else it }
            val rate = (engine.getBpm(0) * 1f / slaveBpm).coerceIn(0.5f, 2.0f)
            engine.setRate(1, rate)
            engine.setRate(0, 1.08f)
            val followed = (engine.getBpm(0) * 1.08f / slaveBpm).coerceIn(0.5f, 2.0f)
            engine.setRate(1, followed)

            engine.setLoop(0, true, 1f)
            val loopStart = engine.loopStart(0)
            val loopEnd = engine.loopEnd(0)
            assertTrue("loop bounds $loopStart..$loopEnd", loopEnd > loopStart)
            Thread.sleep(1200)
            val pos = engine.position(0)
            assertTrue("loop wrap pos=$pos end=$loopEnd", pos <= loopEnd + 0.15)

            val info = engine.streamInfo()
            assertTrue(info.available)
            assertTrue(info.sampleRate > 0)
        } finally {
            engine.play(0, false)
            engine.play(1, false)
            engine.unload(0)
            engine.unload(1)
            engine.close()
            aFile.delete()
            bFile.delete()
        }
    }
}

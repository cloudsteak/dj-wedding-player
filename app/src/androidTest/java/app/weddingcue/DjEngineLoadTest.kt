package app.weddingcue

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.weddingcue.engine.DjEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DjEngineLoadTest {
    @Test
    fun loadPlayAndReloadTwentyTimes() {
        val aFile = AndroidTestAssets.copyToCache("loopclick.wav", "load-loopclick.wav")
        val bFile = AndroidTestAssets.copyToCache("good.mp3", "load-good.mp3")
        val engine = DjEngine()
        try {
            assertTrue(engine.created)
            assertTrue("dj_start failed: ${engine.lastError()}", engine.start())
            repeat(20) { pass ->
                assertTrue("pass $pass deck A: ${engine.lastError()}", engine.load(0, aFile.absolutePath))
                assertTrue("pass $pass deck B: ${engine.lastError()}", engine.load(1, bFile.absolutePath))
                assertTrue("pass $pass deck A: ${engine.lastError()}", engine.loaded(0))
                assertTrue("pass $pass deck B: ${engine.lastError()}", engine.loaded(1))
                engine.play(0, true)
                engine.play(1, true)
                Thread.sleep(250)
                assertTrue(engine.playing(0))
                assertTrue(engine.playing(1))
                engine.play(0, false)
                engine.play(1, false)
                engine.unload(0)
                engine.unload(1)
            }
        } finally {
            engine.close()
            aFile.delete()
            bFile.delete()
        }
    }
}

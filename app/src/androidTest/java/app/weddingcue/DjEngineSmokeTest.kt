package app.weddingcue

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.weddingcue.engine.DjEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DjEngineSmokeTest {
    @Test
    fun libraryLoadsAndCreateDestroyWorks() {
        val engine = DjEngine()
        try {
            assertTrue("dj_create returned a null handle", engine.created)
            assertTrue("native handle should stay non-zero until close", engine.handle != 0L)
        } finally {
            engine.close()
        }
        assertTrue("handle cleared after destroy", engine.handle == 0L)
    }
}

package app.weddingcue

import android.Manifest
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.weddingcue.engine.DjEngine
import app.weddingcue.engine.EngineTrackAccess
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DjEngineControlTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.READ_MEDIA_AUDIO)

    @Test
    fun playSyncKeylockAndLoop() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uris = queryTwoTracks(context)
        assertTrue(uris.size >= 2)
        val access = EngineTrackAccess(context)
        val engine = DjEngine()
        val a = access.open(uris[0])
        val b = access.open(uris[1])
        try {
            assertTrue(engine.start())
            assertTrue(engine.load(0, a.path))
            assertTrue(engine.load(1, b.path))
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
            a.close()
            b.close()
            engine.close()
        }
    }

    private fun queryTwoTracks(context: android.content.Context): List<android.net.Uri> {
        val out = ArrayList<android.net.Uri>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID),
            null,
            null,
            "${MediaStore.Audio.Media._ID} DESC",
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            while (cursor.moveToNext() && out.size < 2) {
                val id = cursor.getLong(idCol)
                out += android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
            }
        }
        return out
    }
}

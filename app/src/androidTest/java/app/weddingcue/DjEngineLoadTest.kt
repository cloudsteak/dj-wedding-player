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
class DjEngineLoadTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.READ_MEDIA_AUDIO)

    @Test
    fun loadPlayAndReloadTwentyTimes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uris = queryTwoTracks(context)
        assertTrue("Need two audio files on the tablet", uris.size >= 2)
        val access = EngineTrackAccess(context)
        val engine = DjEngine()
        try {
            assertTrue(engine.created)
            assertTrue("dj_start failed: ${engine.lastError()}", engine.start())
            repeat(20) { pass ->
                val a = openForEngine(access, engine, 0, uris[0])
                val b = openForEngine(access, engine, 1, uris[1])
                try {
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
                } finally {
                    a.close()
                    b.close()
                }
            }
        } finally {
            engine.close()
        }
    }

    private fun openForEngine(
        access: EngineTrackAccess,
        engine: DjEngine,
        deck: Int,
        uri: android.net.Uri,
    ): EngineTrackAccess.OpenedTrack {
        val fdTrack = access.open(uri)
        if (engine.load(deck, fdTrack.path)) return fdTrack
        fdTrack.close()
        val cached = access.copyToCache(uri)
        if (engine.load(deck, cached.path)) return cached
        cached.close()
        throw AssertionError("load deck $deck failed: ${engine.lastError()}")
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

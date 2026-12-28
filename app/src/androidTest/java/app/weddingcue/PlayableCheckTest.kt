package app.weddingcue

import android.Manifest
import android.provider.MediaStore
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.weddingcue.data.AppDatabase
import app.weddingcue.data.TrackFileStatus
import app.weddingcue.engine.TrackAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlayableCheckTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.READ_MEDIA_AUDIO)

    @Test
    fun bundledAssetsMatchPlayableDefinition() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val analyzer = TrackAnalyzer(context, AppDatabase.create(context))
        val good = statusOf(analyzer, copyAsset("good.mp3"))
        val truncated = statusOf(analyzer, copyAsset("truncated.mp3"))
        val random = statusOf(analyzer, copyAsset("random.mp3"))
        val empty = statusOf(analyzer, copyAsset("empty.mp3"))
        assertEquals(TrackFileStatus.OK, good)
        assertEquals(TrackFileStatus.DAMAGED, truncated)
        assertEquals(TrackFileStatus.DAMAGED, random)
        assertEquals(TrackFileStatus.DAMAGED, empty)
        val aiff = statusOf(analyzer, writeToneAiff("playable-tone.aiff", frames = 44100, declared = 44100))
        val shortAiff = statusOf(analyzer, writeToneAiff("playable-short.aiff", frames = 1000, declared = 44100 * 4))
        assertEquals(TrackFileStatus.OK, aiff)
        assertEquals(TrackFileStatus.DAMAGED, shortAiff)
        val measured = analyzer.measureFile(android.net.Uri.fromFile(
            writeToneAiff("playable-tone.aiff", frames = 44100, declared = 44100),
        ))
        assertNotNull(measured)
        assertEquals("aiff-native", measured!!.decoderName)
        assertEquals(44100L, measured.trace.decodedFrames)
        val engine = app.weddingcue.engine.DjEngine()
        try {
            val loaded = engine.load(0, writeToneAiff("playable-load.aiff", frames = 44100, declared = 44100).absolutePath)
            assertEquals(true, loaded)
            org.junit.Assert.assertTrue(engine.duration(0) > 0.9)
        } finally {
            engine.close()
        }
    }

    private fun writeToneAiff(name: String, frames: Int, declared: Int): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, name)
        val pcm = ByteArray(frames * 2)
        val comm = java.io.ByteArrayOutputStream()
        comm.write(byteArrayOf(0, 1))
        comm.write(be32(declared))
        comm.write(byteArrayOf(0, 16))
        comm.write(byteArrayOf(0x40, 0x0E, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0))
        val ssnd = java.io.ByteArrayOutputStream()
        ssnd.write(be32(0))
        ssnd.write(be32(0))
        ssnd.write(pcm)
        val body = java.io.ByteArrayOutputStream()
        fun chunk(id: String, data: ByteArray) {
            body.write(id.toByteArray(Charsets.US_ASCII))
            body.write(be32(data.size))
            body.write(data)
            if (data.size and 1 == 1) body.write(0)
        }
        chunk("COMM", comm.toByteArray())
        chunk("SSND", ssnd.toByteArray())
        val payload = body.toByteArray()
        file.outputStream().use { out ->
            out.write("FORM".toByteArray(Charsets.US_ASCII))
            out.write(be32(4 + payload.size))
            out.write("AIFF".toByteArray(Charsets.US_ASCII))
            out.write(payload)
        }
        return file
    }

    private fun be32(value: Int) = byteArrayOf(
        (value shr 24).toByte(),
        (value shr 16).toByte(),
        (value shr 8).toByte(),
        value.toByte(),
    )

    @Test
    fun viberMessageIsDamagedWhenPresent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = findNamed(context, "viber_message.mp3")
        if (uri == null) {
            Log.i(TAG, "viber_message.mp3 not on tablet")
            return
        }
        val analyzer = TrackAnalyzer(context, AppDatabase.create(context))
        val reason = analyzer.checkPlayable(uri)
        Log.i(TAG, "viber_message.mp3 reason=${reason ?: "ok"}")
        assertNotNull("expected DAMAGED", reason)
    }

    private fun statusOf(analyzer: TrackAnalyzer, file: File): String {
        val reason = analyzer.checkPlayable(android.net.Uri.fromFile(file))
        Log.i(TAG, "${file.name} reason=${reason ?: "ok"} size=${file.length()}")
        return if (reason == null) TrackFileStatus.OK else TrackFileStatus.DAMAGED
    }

    private fun copyAsset(name: String): File {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dest = File(instrumentation.targetContext.cacheDir, "playable-$name")
        instrumentation.context.assets.open(name).use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        }
        return dest
    }

    private fun findNamed(context: android.content.Context, displayName: String): android.net.Uri? {
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME),
            "${MediaStore.Audio.Media.DISPLAY_NAME}=?",
            arrayOf(displayName),
            null,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            if (cursor.moveToFirst()) {
                return android.content.ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    cursor.getLong(idCol),
                )
            }
        }
        return null
    }

    companion object {
        private const val TAG = "PLAYABLE_TMP"
    }
}

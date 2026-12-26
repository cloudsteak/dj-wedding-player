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
    }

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

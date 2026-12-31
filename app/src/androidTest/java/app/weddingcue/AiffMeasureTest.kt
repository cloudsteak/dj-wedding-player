package app.weddingcue

import android.Manifest
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.weddingcue.data.AppDatabase
import app.weddingcue.data.TrackEntity
import app.weddingcue.data.TrackFileStatus
import app.weddingcue.data.WaveformStore
import app.weddingcue.engine.DjEngine
import app.weddingcue.engine.TrackAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Tablet measurement for WAV versus AIFF. Reads files pushed to the debug app's
 * external files directory. Does not touch the real library database.
 */
@RunWith(AndroidJUnit4::class)
class AiffMeasureTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.READ_MEDIA_AUDIO)

    @Test
    fun measureEquivalenceAndTiming() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.getExternalFilesDir(null), "aiff-measure")
        val report = File(dir, "report.txt")
        val lines = ArrayList<String>()
        fun log(line: String) {
            lines += line
            Log.i(TAG, line)
        }

        val eq = listOf("eq.wav", "eq-16.aiff", "eq-24.aiff", "eq-sowt24.aifc")
        val timingWav = File(dir, "timing.wav")
        val timingAiff = File(dir, "timing.aiff")
        val missing = (eq.map { File(dir, it) } + timingWav + timingAiff)
            .filter { file -> !file.isFile || file.length() <= 0L }
            .map { it.name }
        assumeTrue(
            "AIFF measure inputs missing in $dir: $missing. Push eq.wav, eq-16.aiff, eq-24.aiff, eq-sowt24.aifc, timing.wav, timing.aiff to run this measurement.",
            missing.isEmpty(),
        )
        for (name in eq) {
            val file = File(dir, name)
            log(analyzeOne(context, file, "eq-$name"))
        }
        log(timeFormat(context, timingWav, "timing-wav"))
        log(timeFormat(context, timingAiff, "timing-aiff"))

        report.writeText(lines.joinToString("\n") + "\n")
    }

    private fun analyzeOne(context: android.content.Context, file: File, id: String): String {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val analyzer = TrackAnalyzer(context, db)
        val done = CountDownLatch(1)
        analyzer.onDone = { _, _ -> done.countDown() }
        val track = TrackEntity(
            id = id,
            title = file.name,
            artist = "",
            fileName = file.name,
            durationMs = 0L,
            source = "tablet",
            playUri = Uri.fromFile(file).toString(),
            folderUri = null,
            driveFileId = null,
            downloaded = false,
            readable = true,
            sizeBytes = file.length(),
            bpm = null,
            firstBeatMs = null,
            rms = null,
            analysisState = "none",
            peak = null,
            fileStatus = TrackFileStatus.PENDING,
        )
        runBlocking { db.tracks().upsert(track) }
        val playable = analyzer.checkPlayable(Uri.fromFile(file)) ?: "ok"
        analyzer.enqueue(id)
        assertTrue("analysis timed out for ${file.name}", done.await(8, TimeUnit.MINUTES))
        val stored = runBlocking { db.tracks().get(id) }
        val wave = WaveformStore.load(context, id)
        val points = wave?.data?.bucketCount(0) ?: -1
        WaveformStore.file(context, id).delete()
        db.close()
        return listOf(
            "file=${file.name}",
            "playable=$playable",
            "status=${stored?.fileStatus}",
            "reason=${stored?.fileStatusReason}",
            "peak=${stored?.peak}",
            "rms=${stored?.rms}",
            "bpm=${stored?.bpm}",
            "firstBeatMs=${stored?.firstBeatMs}",
            "durationMs=${stored?.durationMs}",
            "waveformPoints=$points",
            "decoderHint=${if (file.name.endsWith(".wav")) "mediacodec" else "aiff-native"}",
        ).joinToString(" ")
    }

    private fun timeFormat(context: android.content.Context, file: File, label: String): String {
        val analysis = LongArray(3)
        val load = LongArray(3)
        for (run in 0 until 3) {
            analysis[run] = timeAnalysis(context, file, "$label-a-$run")
            load[run] = timeLoad(file)
        }
        return "timing label=$label analysisMs=${analysis.joinToString(",")} loadMs=${load.joinToString(",")}"
    }

    private fun timeAnalysis(context: android.content.Context, file: File, id: String): Long {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val analyzer = TrackAnalyzer(context, db)
        val done = CountDownLatch(1)
        analyzer.onDone = { _, _ -> done.countDown() }
        runBlocking {
            db.tracks().upsert(
                TrackEntity(
                    id = id,
                    title = file.name,
                    artist = "",
                    fileName = file.name,
                    durationMs = 0L,
                    source = "tablet",
                    playUri = Uri.fromFile(file).toString(),
                    folderUri = null,
                    driveFileId = null,
                    downloaded = false,
                    readable = true,
                    sizeBytes = file.length(),
                    bpm = null,
                    firstBeatMs = null,
                    rms = null,
                    analysisState = "none",
                    peak = null,
                    fileStatus = TrackFileStatus.PENDING,
                ),
            )
        }
        val start = SystemClock.elapsedRealtime()
        analyzer.enqueue(id)
        assertTrue("timing analysis timed out", done.await(12, TimeUnit.MINUTES))
        val elapsed = SystemClock.elapsedRealtime() - start
        val stored = runBlocking { db.tracks().get(id) }
        WaveformStore.file(context, id).delete()
        db.close()
        assertTrue("timing status ${stored?.fileStatus} ${stored?.fileStatusReason}", stored?.fileStatus == TrackFileStatus.OK)
        return elapsed
    }

    private fun timeLoad(file: File): Long {
        val engine = DjEngine()
        try {
            assertTrue(engine.created)
            val start = SystemClock.elapsedRealtime()
            val ok = engine.load(0, file.absolutePath)
            val elapsed = SystemClock.elapsedRealtime() - start
            assertTrue("load failed ${engine.lastError()}", ok && engine.loaded(0))
            engine.unload(0)
            return elapsed
        } finally {
            engine.close()
        }
    }

    companion object {
        private const val TAG = "AIFF_MEASURE"
    }
}

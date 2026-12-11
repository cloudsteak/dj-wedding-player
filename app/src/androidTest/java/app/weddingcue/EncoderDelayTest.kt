package app.weddingcue

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.weddingcue.data.AppDatabase
import app.weddingcue.engine.TrackAnalyzer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * T2. The click files live in androidTest/assets/t2. The first click is sample
 * 22050, which is 500 ms at 44.1 kHz. No per-format offset is applied.
 * Run on the tablet. The numbers are in this test's stdout and in logcat under T2.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class EncoderDelayTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var analyzer: TrackAnalyzer
    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        database = androidx.room.Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analyzer = TrackAnalyzer(context, database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun clickStaysWithinTwoMillisecondsOnEveryFormat() {
        val rows = FILES.map { name -> measure(name) }
        val report = buildString {
            appendLine("T2 click at 500.000 ms, 125.000 BPM, 44100 Hz")
            appendLine("file | firstBeatMs | nearest grid line to 500 | player click ms | decoder")
            rows.forEach { row ->
                appendLine(
                    "${row.file} | ${row.analyzerMs ?: "null"} | ${row.nearestLineMs ?: "null"} | " +
                        "${row.playerMs ?: "null"} | ${row.decoder}",
                )
            }
        }
        Log.i(TAG, report)
        println(report)
        val failures = ArrayList<String>()
        for (row in rows) {
            if (row.analyzerMs == null || row.playerMs == null) {
                failures += "${row.file}: missing analyzer=${row.analyzerMs} player=${row.playerMs}"
                continue
            }
            val analyzerError = abs(row.analyzerMs - TRUTH_MS)
            val playerError = abs(row.playerMs - TRUTH_MS)
            val between = abs(row.analyzerMs - row.playerMs)
            if (analyzerError > TOLERANCE_MS || playerError > TOLERANCE_MS || between > TOLERANCE_MS) {
                failures += "${row.file}: analyzer ${row.analyzerMs} ms, player ${row.playerMs} ms, " +
                    "truth error $analyzerError / $playerError ms, between $between ms"
            }
        }
        if (failures.isNotEmpty()) {
            fail("$report\n${failures.joinToString("\n")}\nNo offset was applied.")
        }
        assertTrue(rows.size == FILES.size)
    }

    private fun measure(name: String): Row {
        val file = File(context.cacheDir, name)
        context.assets.open("t2/$name").use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        val uri = Uri.fromFile(file)
        val analyzed = analyzer.measureFile(uri)
        val playerMs = playClickMs(uri)
        return Row(
            name,
            analyzed?.firstBeatMs?.toDouble(),
            playerMs,
            analyzed?.decoderName ?: "",
            nearestGridLine(analyzed?.firstBeatMs, analyzed?.bpm),
        )
    }

    private fun playClickMs(uri: Uri): Double? {
        val capture = ClickCapture()
        val player = ExoPlayer.Builder(context)
            .setRenderersFactory(object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(
                    context: android.content.Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean,
                ): AudioSink {
                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(false)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf<AudioProcessor>(capture))
                        .build()
                }
            })
            .build()
        val ended = CountDownLatch(1)
        val error = AtomicReference<String?>(null)
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) ended.countDown()
            }

            override fun onPlayerError(playbackError: androidx.media3.common.PlaybackException) {
                error.set(playbackError.errorCodeName)
                ended.countDown()
            }
        })
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.play()
        val ready = ended.await(8, TimeUnit.SECONDS) || capture.frames.get() > 44_100
        player.pause()
        player.release()
        if (!ready && error.get() != null) return null
        return capture.firstClickMs()
    }

    private fun nearestGridLine(firstBeatMs: Long?, bpm: Float?): Double? {
        if (firstBeatMs == null || bpm == null || bpm <= 0f) return null
        val period = 60_000.0 / bpm
        val k = kotlin.math.round((TRUTH_MS - firstBeatMs) / period)
        return firstBeatMs + k * period
    }

    private data class Row(
        val file: String,
        val analyzerMs: Double?,
        val playerMs: Double?,
        val decoder: String,
        val nearestLineMs: Double?,
    )

    private class ClickCapture : AudioProcessor {
        private var rate = 44_100
        private var channels = 2
        private var encoding = C.ENCODING_PCM_16BIT
        private var ended = false
        private var pending = AudioProcessor.EMPTY_BUFFER
        val frames = java.util.concurrent.atomic.AtomicInteger(0)
        private val loud = ArrayList<Int>()

        override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            rate = inputAudioFormat.sampleRate
            channels = inputAudioFormat.channelCount.coerceAtLeast(1)
            encoding = inputAudioFormat.encoding
            return inputAudioFormat
        }

        override fun isActive(): Boolean = true

        override fun queueInput(inputBuffer: ByteBuffer) {
            val copy = ByteBuffer.allocate(inputBuffer.remaining()).order(ByteOrder.nativeOrder())
            val view = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            if (encoding == C.ENCODING_PCM_FLOAT) {
                val count = view.remaining() / 4
                var index = 0
                while (index + channels <= count) {
                    var peak = 0f
                    for (channel in 0 until channels) {
                        peak = maxOf(peak, abs(view.float))
                        index++
                    }
                    note(peak)
                }
            } else {
                val count = view.remaining() / 2
                var index = 0
                while (index + channels <= count) {
                    var peak = 0
                    for (channel in 0 until channels) {
                        peak = maxOf(peak, abs(view.short.toInt()))
                        index++
                    }
                    note(peak / 32768f)
                }
            }
            copy.put(inputBuffer)
            copy.flip()
            pending = copy
        }

        private fun note(peak: Float) {
            val frame = frames.getAndIncrement()
            if (peak >= 0.2f && loud.size < 8) loud += frame
        }

        fun firstClickMs(): Double? {
            val frame = loud.firstOrNull() ?: return null
            return frame * 1000.0 / rate
        }

        override fun queueEndOfStream() {
            ended = true
        }

        override fun getOutput(): ByteBuffer {
            val out = pending
            pending = AudioProcessor.EMPTY_BUFFER
            return out
        }

        override fun isEnded(): Boolean = ended && pending === AudioProcessor.EMPTY_BUFFER

        override fun flush() {
            pending = AudioProcessor.EMPTY_BUFFER
            ended = false
        }

        override fun reset() {
            flush()
            frames.set(0)
            loud.clear()
        }
    }

    private companion object {
        const val TAG = "T2"
        const val TRUTH_MS = 500.0
        const val TOLERANCE_MS = 2.0
        val FILES = listOf(
            "t2_click_125bpm.wav",
            "t2_click_125bpm_cbr.mp3",
            "t2_click_125bpm_vbr.mp3",
            "t2_click_125bpm.m4a",
            "t2_click_125bpm.flac",
        )
    }
}

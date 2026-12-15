package app.weddingcue

import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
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
import app.weddingcue.engine.DecodeTrace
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
 * T2, v2 files. The kick and the 3 kHz tick start at sample 22050 (500 ms).
 * The stored firstBeatMs is wrapped into [0, period). Acceptance uses the grid
 * line nearest to 500 ms, and the first tick in the player output.
 * No per-format offset is applied. Logcat tag: T2.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class EncoderDelayTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    /** The installed app. The player and the analyzer run here. */
    private val context = instrumentation.targetContext
    /** The test APK. The t2 files are packaged in this APK, not in the app. */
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
            appendLine("file | firstBeatMs | nearest grid line to 500 | player click ms | decoder | decode")
            rows.forEach { row ->
                appendLine(
                    "${row.file} | ${row.analyzerMs ?: "null"} | ${row.nearestLineMs ?: "null"} | " +
                        "${row.playerMs ?: "null"} | ${row.decoder} | ${row.trace}",
                )
            }
        }
        Log.i(TAG, report)
        println(report)
        val failures = ArrayList<String>()
        for (row in rows) {
            if (row.nearestLineMs == null || row.playerMs == null) {
                failures += "${row.file}: missing line=${row.nearestLineMs} player=${row.playerMs} raw=${row.analyzerMs}"
                continue
            }
            val lineError = abs(row.nearestLineMs - TRUTH_MS)
            val playerError = abs(row.playerMs - TRUTH_MS)
            if (lineError > TOLERANCE_MS || playerError > TOLERANCE_MS) {
                failures += "${row.file}: nearest line ${row.nearestLineMs} ms (raw ${row.analyzerMs}), " +
                    "player ${row.playerMs} ms, truth error $lineError / $playerError ms"
            }
        }
        val lines = rows.mapNotNull { it.nearestLineMs }
        val players = rows.mapNotNull { it.playerMs }
        if (lines.size == rows.size && lines.max() - lines.min() > TOLERANCE_MS) {
            failures += "nearest lines differ by ${lines.max() - lines.min()} ms across formats"
        }
        if (players.size == rows.size && players.max() - players.min() > TOLERANCE_MS) {
            failures += "player ticks differ by ${players.max() - players.min()} ms across formats"
        }
        if (failures.isNotEmpty()) {
            fail("$report\n${failures.joinToString("\n")}\nNo offset was applied.")
        }
        assertTrue(rows.size == FILES.size)
    }

    private fun measure(name: String): Row {
        val file = File(context.cacheDir, name)
        instrumentation.context.assets.open("t2/$name").use { input ->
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
            formatTrace(analyzed?.trace),
        )
    }

    private fun playClickMs(uri: Uri): Double? {
        val thread = HandlerThread("t2-player")
        thread.start()
        val handler = Handler(thread.looper)
        val capture = ClickCapture()
        val ended = CountDownLatch(1)
        val error = AtomicReference<String?>(null)
        var player: ExoPlayer? = null
        var released = false
        try {
            player = onLooper(handler) {
                ExoPlayer.Builder(context)
                    .setLooper(thread.looper)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        /* handleAudioFocus = */ false,
                    )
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
                    .also { built ->
                        built.addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_ENDED) ended.countDown()
                            }

                            override fun onPlayerError(playbackError: androidx.media3.common.PlaybackException) {
                                error.set(playbackError.errorCodeName)
                                ended.countDown()
                            }
                        })
                        built.setMediaItem(MediaItem.fromUri(uri))
                        built.prepare()
                        built.play()
                    }
            }
            // The latch and the frame poll stay on the test thread. They must not run on the player looper.
            val ready = ended.await(8, TimeUnit.SECONDS) || capture.frames.get() > 44_100
            val playing = checkNotNull(player)
            // pause() stops the renderer. release() resets the processor and would drop the click.
            onLooper(handler) { playing.pause() }
            val clickMs = capture.firstClickMs()
            val heardFrames = capture.frames.get()
            Log.i(TAG, "player frames=$heardFrames clickMs=${clickMs ?: "null"} error=${error.get()}")
            onLooper(handler) { playing.release() }
            val drained = CountDownLatch(1)
            handler.post { drained.countDown() }
            drained.await(2, TimeUnit.SECONDS)
            released = true
            if (!ready && error.get() != null) return null
            if (heardFrames == 0) return null
            return clickMs
        } finally {
            if (!released) {
                player?.let { built ->
                    runCatching {
                        onLooper(handler) { built.release() }
                    }
                }
            }
            thread.quitSafely()
        }
    }

    /** Posts [block] to the player looper and waits for it on the calling thread. */
    private fun <T> onLooper(handler: Handler, block: () -> T): T {
        if (Looper.myLooper() == handler.looper) return block()
        val value = AtomicReference<Result<T>>()
        val done = CountDownLatch(1)
        handler.post {
            value.set(runCatching(block))
            done.countDown()
        }
        check(done.await(20, TimeUnit.SECONDS)) { "player looper did not run the call" }
        return checkNotNull(value.get()) { "player call produced no result" }.getOrThrow()
    }

    private fun formatTrace(trace: DecodeTrace?): String {
        if (trace == null) return "no decode"
        return "KEY_ENCODER_DELAY=${trace.encoderDelay ?: "absent"} " +
            "KEY_ENCODER_PADDING=${trace.encoderPadding ?: "absent"} " +
            "outputDelay=${trace.outputEncoderDelay ?: "absent"} " +
            "outputPadding=${trace.outputEncoderPadding ?: "absent"} " +
            "firstPresentationTimeUs=${trace.firstPresentationTimeUs ?: "none"} " +
            "decodedFrames=${trace.decodedFrames} durationUs=${trace.durationUs}"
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
        val trace: String,
    )

    private class ClickCapture : AudioProcessor {
        @Volatile private var rate = 44_100
        private var channels = 2
        private var encoding = C.ENCODING_PCM_16BIT
        private var ended = false
        private var pending = AudioProcessor.EMPTY_BUFFER
        val frames = java.util.concurrent.atomic.AtomicInteger(0)
        private val loud = ArrayList<Int>()
        private val loudLock = Any()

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

        private var previous = 0f

        private fun note(peak: Float) {
            val frame = frames.getAndIncrement()
            val edge = abs(peak - previous)
            previous = peak
            // The 3 kHz tick is a sharp edge on the same sample as the kick.
            synchronized(loudLock) {
                if (edge >= 0.02f && loud.size < 8) loud += frame
            }
        }

        fun firstClickMs(): Double? {
            val frame = synchronized(loudLock) { loud.firstOrNull() } ?: return null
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
            synchronized(loudLock) { loud.clear() }
            previous = 0f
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

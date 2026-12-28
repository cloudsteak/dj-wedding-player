package app.weddingcue.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import app.weddingcue.data.AppDatabase
import app.weddingcue.data.TrackFileStatus
import app.weddingcue.data.WaveformStore
import app.weddingcue.engine.MixMath
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

data class FileMeasure(
    val firstBeatMs: Long?,
    val bpm: Float?,
    val decoderName: String,
    val trace: DecodeTrace,
)

/** What the platform reported while decoding. Null means the key was absent. */
data class DecodeTrace(
    val encoderDelay: Int?,
    val encoderPadding: Int?,
    val outputEncoderDelay: Int?,
    val outputEncoderPadding: Int?,
    val firstPresentationTimeUs: Long?,
    val decodedFrames: Long,
    val durationUs: Long,
)

/**
 * Offline waveform and beat analysis. One background thread, so a playing deck
 * is not blocked by decoding the next file.
 */
class TrackAnalyzer(
    private val context: Context,
    private val db: AppDatabase,
) {
    var onDone: ((trackId: String, previousFirstBeatMs: Long?) -> Unit)? = null

    private val _remaining = MutableStateFlow(0)

    /** Tracks waiting or currently being measured. */
    val remaining: StateFlow<Int> = _remaining

    private val queue = ArrayDeque<String>()
    private val pending = HashSet<String>()
    private val thread = HandlerThread("weddingcue-analysis", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private var draining = false
    private val nativeEngine = DjEngine()
    private val access = EngineTrackAccess(context.applicationContext)

    fun enqueue(trackId: String) {
        enqueueAll(listOf(trackId))
    }

    /** Adds every id, then reports how many tracks are still waiting, including this batch. */
    fun enqueueAll(ids: Collection<String>, onQueued: (Int) -> Unit = {}) {
        handler.post {
            for (id in ids) {
                if (id in pending) continue
                pending.add(id)
                queue.add(id)
            }
            publishRemaining()
            if (!draining && pending.isNotEmpty()) {
                draining = true
                handler.post { drain() }
            }
            val left = pending.size
            main.post { onQueued(left) }
        }
    }

    private fun drain() {
        while (true) {
            val id = if (queue.isEmpty()) null else queue.removeFirst()
            if (id == null) break
            val previousBeat = try {
                analyze(id)
            } catch (_: Exception) {
                markDamaged(id, "exception")
                null
            }
            pending.remove(id)
            publishRemaining()
            main.post { onDone?.invoke(id, previousBeat) }
            Thread.yield()
        }
        draining = false
        publishRemaining()
    }

    private fun publishRemaining() {
        _remaining.value = pending.size
    }

    private fun analyze(trackId: String): Long? {
        val track = kotlinx.coroutines.runBlocking { db.tracks().get(trackId) } ?: return null
        val previousBeat = track.firstBeatMs
        val uriValue = track.playUri ?: run {
            markDamaged(trackId, "missing_uri", track)
            return previousBeat
        }
        val uri = Uri.parse(uriValue)
        val stamp = stamp(uri, track.sizeBytes, track.modifiedMs)
        if (TrackFileStatus.normalize(track.fileStatus) == TrackFileStatus.DAMAGED &&
            !TrackFileStatus.fileChanged(stamp.size, stamp.modifiedMs, track.checkedSizeBytes, track.checkedModifiedMs)
        ) {
            return previousBeat
        }
        val nativeReason = nativePlayableReason(uri)
        if (nativeReason != null) {
            markDamaged(trackId, nativeReason, track, stamp)
            return previousBeat
        }
        val decoded = decode(uri)
        if (decoded == null) {
            markDamaged(trackId, "decode_failed", track, stamp)
            return previousBeat
        }
        WaveformStore.save(context, trackId, WaveformAnalysis.encode(decoded.waveform))
        val beat = if (track.gridLocked) null else BeatGrid.detect(decoded.bass, decoded.hopMs)
        val downbeat = if (beat == null) {
            null
        } else {
            GridQuality.downbeat(
                decoded.bass,
                decoded.lowHop,
                decoded.midHop,
                decoded.highHop,
                decoded.hopMs,
                beat.bpm,
                beat.firstBeatMs,
            )
        }
        val stored = StoredGrid(
            track.bpm,
            track.firstBeatMs,
            track.downbeatBeatIndex,
            track.downbeatConfident,
            track.tempoStable,
        )
        val measured = if (beat == null || downbeat == null) {
            null
        } else {
            StoredGrid(beat.bpm, beat.firstBeatMs, downbeat.first, downbeat.second, beat.tempoStable)
        }
        val kept = mergeAnalysis(track.gridLocked, stored, measured)
        kotlinx.coroutines.runBlocking {
            val latestPeak = db.tracks().get(trackId)?.peak
            db.tracks().updateAnalysis(
                id = trackId,
                bpm = kept?.bpm,
                firstBeatMs = kept?.firstBeatMs,
                rms = decoded.rms,
                peak = latestPeak ?: decoded.peak,
                state = "ready",
                readable = true,
                durationMs = decoded.durationMs,
                musicalKey = decoded.musicalKey,
                downbeatBeatIndex = kept?.downbeatBeatIndex ?: 0,
                downbeatConfident = kept?.downbeatConfident ?: false,
                tempoStable = kept?.tempoStable ?: true,
                gridLocked = track.gridLocked,
                fileStatus = TrackFileStatus.OK,
                fileStatusReason = null,
                checkedSizeBytes = stamp.size,
                checkedModifiedMs = stamp.modifiedMs,
            )
        }
        return previousBeat
    }

    /** Native load-decoder check used by analysis and instrumented tests. */
    fun checkPlayable(uri: Uri): String? = nativePlayableReason(uri)

    private fun nativePlayableReason(uri: Uri): String? {
        var opened = try {
            access.open(uri)
        } catch (_: Exception) {
            return "open_failed"
        }
        try {
            var reason = nativeEngine.checkPlayable(opened.path)
            if (reason.isNotEmpty() && opened.usedFdPath) {
                opened.close()
                opened = access.copyToCache(uri)
                reason = nativeEngine.checkPlayable(opened.path)
            }
            return reason.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            return "native_failed"
        } finally {
            opened.close()
        }
    }

    private fun markDamaged(
        trackId: String,
        reason: String,
        track: app.weddingcue.data.TrackEntity? = null,
        stamp: Stamp? = null,
    ) {
        val current = track ?: kotlinx.coroutines.runBlocking { db.tracks().get(trackId) } ?: return
        val checked = stamp ?: Stamp(current.sizeBytes, current.modifiedMs)
        kotlinx.coroutines.runBlocking {
            db.tracks().updateFileStatus(
                id = trackId,
                fileStatus = TrackFileStatus.DAMAGED,
                fileStatusReason = reason.take(80),
                checkedSizeBytes = checked.size,
                checkedModifiedMs = checked.modifiedMs,
                analysisState = "failed",
                readable = current.playUri != null,
            )
        }
    }

    private data class Stamp(val size: Long, val modifiedMs: Long)

    private fun stamp(uri: Uri, fallbackSize: Long, fallbackModified: Long): Stamp {
        if (uri.scheme == "file") {
            val file = File(uri.path ?: return Stamp(fallbackSize, fallbackModified))
            return Stamp(file.length(), file.lastModified())
        }
        val size = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: fallbackSize
        }.getOrDefault(fallbackSize)
        val modified = runCatching {
            androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)?.lastModified()
        }.getOrNull()?.takeIf { it > 0L } ?: fallbackModified
        return Stamp(if (size > 0L) size else fallbackSize, modified)
    }

    private fun decode(uri: Uri): Decoded? {
        if (looksLikeAiff(uri)) {
            return decodeAiff(uri)
        }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
        } catch (_: Exception) {
            extractor.release()
            return null
        }
        var trackIndex = -1
        var format: MediaFormat? = null
        for (index in 0 until extractor.trackCount) {
            val candidate = extractor.getTrackFormat(index)
            val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                trackIndex = index
                format = candidate
                break
            }
        }
        if (trackIndex < 0 || format == null) {
            extractor.release()
            return null
        }
        extractor.selectTrack(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: run {
            extractor.release()
            return null
        }
        val codec = try {
            MediaCodec.createDecoderByType(mime)
        } catch (_: Exception) {
            extractor.release()
            return null
        }
        try {
            codec.configure(format, null, null, 0)
            codec.start()
        } catch (_: Exception) {
            codec.release()
            extractor.release()
            return null
        }

        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE, 44_100)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1).coerceAtLeast(1)
        var encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        val encoderDelay = format.optionalInt(MediaFormat.KEY_ENCODER_DELAY)
        val encoderPadding = format.optionalInt(MediaFormat.KEY_ENCODER_PADDING)
        var outputEncoderDelay: Int? = null
        var outputEncoderPadding: Int? = null
        var firstPresentationTimeUs: Long? = null
        var buckets = WaveformBuckets(sampleRate)
        var split = BandSplit(sampleRate)
        var hop = max(1, sampleRate / 200)
        var hopMs = hop * 1000f / sampleRate.coerceAtLeast(1)
        val bass = ArrayList<Float>(16_384)
        val lowHop = ArrayList<Float>(16_384)
        val midHop = ArrayList<Float>(16_384)
        val highHop = ArrayList<Float>(16_384)
        var bassAcc = 0.0
        var lowAcc = 0.0
        var midAcc = 0.0
        var highAcc = 0.0
        var bassCount = 0
        var beatLow = Biquad.lowpass(sampleRate, 140.0)
        var sampleCount = 0L
        var loudest = LoudestWindow((sampleRate * MixMath.LOUDNESS_WINDOW_MS / 1000).coerceAtLeast(1))
        val peakMeter = TrackPeakMeter()
        val key = MusicalKey.Collector()
        val decoderName = codec.name
        Log.i(
            TAG,
            "decoder $decoderName KEY_ENCODER_DELAY=${encoderDelay ?: "absent"} " +
                "KEY_ENCODER_PADDING=${encoderPadding ?: "absent"}",
        )
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var steps = 0
        fun take(sample: Float) {
            val low = split.low(sample)
            val mid = split.mid(sample)
            val high = split.high(sample)
            key.push(sample, sampleRate)
            buckets.push(sample, low, mid, high)
            loudest.push(sample)
            bassAcc += abs(beatLow.process(sample)).toDouble()
            lowAcc += abs(low).toDouble()
            midAcc += abs(mid).toDouble()
            highAcc += abs(high).toDouble()
            bassCount++
            sampleCount++
            if (bassCount >= hop) {
                bass.add((bassAcc / bassCount).toFloat())
                lowHop.add((lowAcc / bassCount).toFloat())
                midHop.add((midAcc / bassCount).toFloat())
                highHop.add((highAcc / bassCount).toFloat())
                bassAcc = 0.0
                lowAcc = 0.0
                midAcc = 0.0
                highAcc = 0.0
                bassCount = 0
            }
        }
        while (!outputDone && steps++ < 2_000_000) {
            if (!inputDone) {
                val inIndex = codec.dequeueInputBuffer(8_000)
                if (inIndex >= 0) {
                    val buffer = codec.getInputBuffer(inIndex)
                    val size = if (buffer == null) -1 else extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            when (val outIndex = codec.dequeueOutputBuffer(info, 8_000)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val out = codec.outputFormat
                    sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                    outputEncoderDelay = out.optionalInt(MediaFormat.KEY_ENCODER_DELAY)
                    outputEncoderPadding = out.optionalInt(MediaFormat.KEY_ENCODER_PADDING)
                    channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT, channels).coerceAtLeast(1)
                    encoding = out.getInteger(
                        MediaFormat.KEY_PCM_ENCODING,
                        android.media.AudioFormat.ENCODING_PCM_16BIT,
                    )
                }
                else -> if (outIndex >= 0) {
                    val buffer = codec.getOutputBuffer(outIndex)
                    if (buffer != null && info.size > 0) {
                        if (firstPresentationTimeUs == null) firstPresentationTimeUs = info.presentationTimeUs
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.LITTLE_ENDIAN)
                        if (split.sampleRate != sampleRate) {
                            hop = max(1, sampleRate / 200)
                            hopMs = hop * 1000f / sampleRate.coerceAtLeast(1)
                            if (sampleCount == 0L) {
                                buckets = WaveformBuckets(sampleRate)
                                loudest = LoudestWindow((sampleRate * MixMath.LOUDNESS_WINDOW_MS / 1000).coerceAtLeast(1))
                                peakMeter.reset()
                            }
                            split = BandSplit(sampleRate)
                            beatLow = Biquad.lowpass(sampleRate, 140.0)
                        }
                        if (encoding == android.media.AudioFormat.ENCODING_PCM_FLOAT) {
                            val count = info.size / 4
                            var index = 0
                            while (index + channels <= count) {
                                var mixed = 0f
                                for (channel in 0 until channels) {
                                    val sample = buffer.float
                                    peakMeter.observe(sample)
                                    mixed += sample
                                    index++
                                }
                                take(mixed / channels)
                            }
                        } else {
                            val count = info.size / 2
                            var index = 0
                            while (index + channels <= count) {
                                var mixed = 0f
                                for (channel in 0 until channels) {
                                    val sample = buffer.short / 32768f
                                    peakMeter.observe(sample)
                                    mixed += sample
                                    index++
                                }
                                take(mixed / channels)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            if (steps % 40 == 0) Thread.yield()
        }
        runCatching { codec.stop() }
        codec.release()
        extractor.release()
        if (sampleCount == 0L) return null
        val durationMs = if (durationUs > 0) durationUs / 1000L else sampleCount * 1000L / sampleRate
        val rms = loudest.finish()
        val peak = peakMeter.peak()
        return Decoded(
            buckets.finish(),
            bass.toFloatArray(),
            lowHop.toFloatArray(),
            midHop.toFloatArray(),
            highHop.toFloatArray(),
            rms,
            peak,
            durationMs,
            hopMs,
            key.finish(),
            decoderName,
            DecodeTrace(
                encoderDelay = encoderDelay,
                encoderPadding = encoderPadding,
                outputEncoderDelay = outputEncoderDelay,
                outputEncoderPadding = outputEncoderPadding,
                firstPresentationTimeUs = firstPresentationTimeUs,
                decodedFrames = sampleCount,
                durationUs = durationUs,
            ),
        )
    }

    private fun looksLikeAiff(uri: Uri): Boolean {
        val head = ByteArray(12)
        val read = try {
            val input = if (uri.scheme == "file") {
                uri.path?.let { File(it).inputStream() }
            } else {
                context.contentResolver.openInputStream(uri)
            }
            input?.use { stream ->
                var got = 0
                while (got < head.size) {
                    val n = stream.read(head, got, head.size - got)
                    if (n < 0) break
                    got += n
                }
                got
            } ?: 0
        } catch (_: Exception) {
            0
        }
        if (read < 12) return false
        if (head[0] != 'F'.code.toByte() || head[1] != 'O'.code.toByte() ||
            head[2] != 'R'.code.toByte() || head[3] != 'M'.code.toByte()
        ) {
            return false
        }
        val form = String(head, 8, 4, Charsets.US_ASCII)
        return form == "AIFF" || form == "AIFC"
    }

    /**
     * AIFF analysis uses the native decoder. MediaCodec does not open AIFF.
     * Peak is the loudest channel sample. The analysis sample is the average of
     * every channel, matching the MediaCodec path used by the other formats.
     */
    private fun decodeAiff(uri: Uri): Decoded? {
        var opened = try {
            access.open(uri)
        } catch (_: Exception) {
            return null
        }
        var handle = nativeEngine.aiffOpen(opened.path)
        if (handle == 0L && opened.usedFdPath) {
            opened.close()
            opened = try {
                access.copyToCache(uri)
            } catch (_: Exception) {
                return null
            }
            handle = nativeEngine.aiffOpen(opened.path)
        }
        if (handle == 0L) {
            opened.close()
            return null
        }
        try {
            val info = nativeEngine.aiffInfo(handle)
            if (info.size < 5 || info[0] == 0L) return null
            val sampleRate = info[1].toInt().coerceAtLeast(1)
            val channels = info[2].toInt().coerceAtLeast(1)
            val declaredFrames = info[4]
            val buckets = WaveformBuckets(sampleRate)
            val split = BandSplit(sampleRate)
            val hop = max(1, sampleRate / 200)
            val hopMs = hop * 1000f / sampleRate
            val bass = ArrayList<Float>(16_384)
            val lowHop = ArrayList<Float>(16_384)
            val midHop = ArrayList<Float>(16_384)
            val highHop = ArrayList<Float>(16_384)
            var bassAcc = 0.0
            var lowAcc = 0.0
            var midAcc = 0.0
            var highAcc = 0.0
            var bassCount = 0
            var beatLow = Biquad.lowpass(sampleRate, 140.0)
            var sampleCount = 0L
            val loudest = LoudestWindow((sampleRate * MixMath.LOUDNESS_WINDOW_MS / 1000).coerceAtLeast(1))
            val peakMeter = TrackPeakMeter()
            val key = MusicalKey.Collector()
            fun take(sample: Float) {
                val low = split.low(sample)
                val mid = split.mid(sample)
                val high = split.high(sample)
                key.push(sample, sampleRate)
                buckets.push(sample, low, mid, high)
                loudest.push(sample)
                bassAcc += abs(beatLow.process(sample)).toDouble()
                lowAcc += abs(low).toDouble()
                midAcc += abs(mid).toDouble()
                highAcc += abs(high).toDouble()
                bassCount++
                sampleCount++
                if (bassCount >= hop) {
                    bass.add((bassAcc / bassCount).toFloat())
                    lowHop.add((lowAcc / bassCount).toFloat())
                    midHop.add((midAcc / bassCount).toFloat())
                    highHop.add((highAcc / bassCount).toFloat())
                    bassAcc = 0.0
                    lowAcc = 0.0
                    midAcc = 0.0
                    highAcc = 0.0
                    bassCount = 0
                }
            }
            val block = 1024
            val buf = FloatArray(block * channels)
            while (true) {
                val got = nativeEngine.aiffRead(handle, buf, block)
                if (got <= 0) break
                var index = 0
                repeat(got) {
                    var mixed = 0f
                    for (channel in 0 until channels) {
                        val sample = buf[index++]
                        peakMeter.observe(sample)
                        mixed += sample
                    }
                    take(mixed / channels)
                }
            }
            if (sampleCount == 0L) return null
            val durationFrames = if (declaredFrames > 0L) declaredFrames else sampleCount
            val durationMs = durationFrames * 1000L / sampleRate
            return Decoded(
                buckets.finish(),
                bass.toFloatArray(),
                lowHop.toFloatArray(),
                midHop.toFloatArray(),
                highHop.toFloatArray(),
                loudest.finish(),
                peakMeter.peak(),
                durationMs,
                hopMs,
                key.finish(),
                "aiff-native",
                DecodeTrace(
                    encoderDelay = null,
                    encoderPadding = null,
                    outputEncoderDelay = null,
                    outputEncoderPadding = null,
                    firstPresentationTimeUs = null,
                    decodedFrames = sampleCount,
                    durationUs = durationMs * 1000L,
                ),
            )
        } finally {
            nativeEngine.aiffClose(handle)
            opened.close()
        }
    }

    /** Same decode and grid the library uses. The platform output is not trimmed again. */
    fun measureFile(uri: Uri): FileMeasure? {
        val decoded = decode(uri) ?: return null
        val beat = if (decoded.bass.isEmpty()) null else BeatGrid.detect(decoded.bass, decoded.hopMs)
        return FileMeasure(
            firstBeatMs = beat?.firstBeatMs,
            bpm = beat?.bpm,
            decoderName = decoded.decoderName,
            trace = decoded.trace,
        )
    }

    private data class Decoded(
        val waveform: WaveformData,
        val bass: FloatArray,
        val lowHop: FloatArray,
        val midHop: FloatArray,
        val highHop: FloatArray,
        val rms: Float,
        val peak: Float,
        val durationMs: Long,
        val hopMs: Float,
        val musicalKey: String,
        val decoderName: String,
        val trace: DecodeTrace,
    )

    private fun MediaFormat.optionalInt(key: String): Int? =
        if (containsKey(key)) getInteger(key) else null

    companion object {
        private const val TAG = "WeddingCue"
    }
}

/** Whole-track sample peak on the analysis decode: max absolute channel sample. */
internal class TrackPeakMeter {
    var samplePeak: Float = 0f
        private set

    fun reset() {
        samplePeak = 0f
    }

    fun observe(sample: Float) {
        if (!sample.isFinite()) return
        val amplitude = abs(sample)
        if (amplitude > samplePeak) samplePeak = amplitude
    }

    fun peak(): Float = samplePeak
}

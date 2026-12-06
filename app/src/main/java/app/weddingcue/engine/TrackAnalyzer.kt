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
import app.weddingcue.data.AppDatabase
import app.weddingcue.data.WaveformStore
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Offline waveform and beat analysis. One background thread, so a playing deck
 * is not blocked by decoding the next file.
 */
class TrackAnalyzer(
    private val context: Context,
    private val db: AppDatabase,
) {
    var onDone: ((String) -> Unit)? = null

    private val queue = ArrayDeque<String>()
    private val pending = HashSet<String>()
    private val thread = HandlerThread("weddingcue-analysis", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private var draining = false

    fun enqueue(trackId: String) {
        handler.post {
            if (trackId in pending) return@post
            pending.add(trackId)
            queue.add(trackId)
            if (!draining) {
                draining = true
                handler.post { drain() }
            }
        }
    }

    private fun drain() {
        while (true) {
            val id = if (queue.isEmpty()) null else queue.removeFirst()
            if (id == null) break
            pending.remove(id)
            runCatching { analyze(id) }
            main.post { onDone?.invoke(id) }
            Thread.yield()
        }
        draining = false
    }

    private fun analyze(trackId: String) {
        val track = kotlinx.coroutines.runBlocking { db.tracks().get(trackId) } ?: return
        val uriValue = track.playUri ?: return
        val decoded = decode(Uri.parse(uriValue))
        if (decoded == null) {
            kotlinx.coroutines.runBlocking {
                db.tracks().updateAnalysis(trackId, null, null, null, "failed", false, 0L, "")
            }
            return
        }
        val maxBand = maxOf(
            decoded.low.maxOrNull() ?: 0f,
            decoded.mid.maxOrNull() ?: 0f,
            decoded.high.maxOrNull() ?: 0f,
        ).coerceAtLeast(0.001f)
        val bands = ByteArray(decoded.peaks.size * 3)
        for (index in decoded.peaks.indices) {
            bands[index * 3] = bandByte(decoded.low[index], maxBand)
            bands[index * 3 + 1] = bandByte(decoded.mid[index], maxBand)
            bands[index * 3 + 2] = bandByte(decoded.high[index], maxBand)
        }
        WaveformStore.save(context, trackId, bands)
        val beat = detectBeat(decoded.energy, decoded.hopMs)
        kotlinx.coroutines.runBlocking {
            db.tracks().updateAnalysis(
                id = trackId,
                bpm = beat?.first,
                firstBeatMs = beat?.second,
                rms = decoded.rms,
                state = "ready",
                readable = true,
                durationMs = decoded.durationMs,
                musicalKey = decoded.musicalKey,
            )
        }
    }

    private fun decode(uri: Uri): Decoded? {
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
        val buckets = 1_600
        val peaks = FloatArray(buckets)
        val low = FloatArray(buckets)
        val mid = FloatArray(buckets)
        val high = FloatArray(buckets)
        var split = BandSplit(sampleRate)
        val hop = max(1, sampleRate / 100)
        val energy = ArrayList<Float>(8_192)
        var energyAcc = 0.0
        var energyCount = 0
        var sumSq = 0.0
        var sampleCount = 0L
        val key = MusicalKey.Collector()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var steps = 0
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
                    channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT, channels).coerceAtLeast(1)
                    encoding = out.getInteger(
                        MediaFormat.KEY_PCM_ENCODING,
                        android.media.AudioFormat.ENCODING_PCM_16BIT,
                    )
                }
                else -> if (outIndex >= 0) {
                    val buffer = codec.getOutputBuffer(outIndex)
                    if (buffer != null && info.size > 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.LITTLE_ENDIAN)
                        val durationMs = if (durationUs > 0) durationUs / 1000L else 0L
                        if (split.sampleRate != sampleRate) split = BandSplit(sampleRate)
                        if (encoding == android.media.AudioFormat.ENCODING_PCM_FLOAT) {
                            val count = info.size / 4
                            var index = 0
                            while (index + channels <= count) {
                                var mixed = 0f
                                for (channel in 0 until channels) {
                                    mixed += buffer.float
                                    index++
                                }
                                val sample = mixed / channels
                                key.push(sample, sampleRate)
                                absorb(sample, sampleCount, sampleRate, durationMs, buckets, peaks, low, mid, high, split)
                                sumSq += (sample * sample).toDouble()
                                energyAcc += abs(sample).toDouble()
                                energyCount++
                                sampleCount++
                                if (energyCount >= hop) {
                                    energy.add((energyAcc / energyCount).toFloat())
                                    energyAcc = 0.0
                                    energyCount = 0
                                }
                            }
                        } else {
                            val count = info.size / 2
                            var index = 0
                            while (index + channels <= count) {
                                var mixed = 0
                                for (channel in 0 until channels) {
                                    mixed += buffer.short.toInt()
                                    index++
                                }
                                val sample = (mixed / channels) / 32768f
                                key.push(sample, sampleRate)
                                absorb(sample, sampleCount, sampleRate, durationMs, buckets, peaks, low, mid, high, split)
                                sumSq += (sample * sample).toDouble()
                                energyAcc += abs(sample).toDouble()
                                energyCount++
                                sampleCount++
                                if (energyCount >= hop) {
                                    energy.add((energyAcc / energyCount).toFloat())
                                    energyAcc = 0.0
                                    energyCount = 0
                                }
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
        val rms = sqrt(sumSq / sampleCount).toFloat()
        return Decoded(peaks, low, mid, high, energy.toFloatArray(), rms, durationMs, 10f, key.finish())
    }

    private fun bandByte(value: Float, maxBand: Float): Byte {
        return ((value / maxBand) * 255f).roundToInt().coerceIn(0, 255).toByte()
    }

    private fun absorb(
        sample: Float,
        sampleIndex: Long,
        sampleRate: Int,
        durationMs: Long,
        buckets: Int,
        peaks: FloatArray,
        low: FloatArray,
        mid: FloatArray,
        high: FloatArray,
        split: BandSplit,
    ) {
        val bucket = if (durationMs > 0) {
            val ms = sampleIndex * 1000L / sampleRate
            ((ms * buckets) / durationMs).toInt().coerceIn(0, buckets - 1)
        } else {
            0
        }
        val value = abs(sample)
        if (value > peaks[bucket]) peaks[bucket] = value
        val bass = abs(split.low(sample))
        val middle = abs(split.mid(sample))
        val treble = abs(split.high(sample))
        if (bass > low[bucket]) low[bucket] = bass
        if (middle > mid[bucket]) mid[bucket] = middle
        if (treble > high[bucket]) high[bucket] = treble
    }

    private fun detectBeat(energy: FloatArray, hopMs: Float): Pair<Float, Long>? {
        if (energy.size < 400) return null
        val onset = FloatArray(energy.size)
        for (index in 1 until energy.size) {
            val delta = energy[index] - energy[index - 1]
            onset[index] = if (delta > 0f) delta else 0f
        }
        val minLag = (60_000f / 180f / hopMs).roundToInt().coerceAtLeast(1)
        val maxLag = min((60_000f / 70f / hopMs).roundToInt(), onset.size / 2)
        if (maxLag <= minLag) return null
        var bestLag = minLag
        var best = 0.0
        for (lag in minLag..maxLag) {
            var score = 0.0
            var index = 0
            var count = 0
            while (index + lag < onset.size) {
                score += onset[index] * onset[index + lag]
                index++
                count++
            }
            if (count > 0) score /= count
            if (score > best) {
                best = score
                bestLag = lag
            }
        }
        if (best <= 0.0) return null
        val bpm = ((60_000f / (bestLag * hopMs)) * 10f).roundToInt() / 10f
        if (bpm !in 70f..180f) return null
        var first = 0
        var firstValue = -1f
        val search = min(onset.size - 1, bestLag * 2)
        for (index in 0..search) {
            if (onset[index] > firstValue) {
                firstValue = onset[index]
                first = index
            }
        }
        return bpm to (first * hopMs).toLong()
    }

    private data class Decoded(
        val peaks: FloatArray,
        val low: FloatArray,
        val mid: FloatArray,
        val high: FloatArray,
        val energy: FloatArray,
        val rms: Float,
        val durationMs: Long,
        val hopMs: Float,
        val musicalKey: String,
    )
}

/** Bass below 250 Hz, mid up to 2.5 kHz, treble above that. Red, green, and blue in Serato. */
private class BandSplit(val sampleRate: Int) {
    private val lowPass = Biquad.lowpass(sampleRate, 250.0)
    private val midHigh = Biquad.highpass(sampleRate, 250.0)
    private val midLow = Biquad.lowpass(sampleRate, 2_500.0)
    private val highPass = Biquad.highpass(sampleRate, 2_500.0)

    fun low(sample: Float): Float = lowPass.process(sample)

    fun mid(sample: Float): Float = midLow.process(midHigh.process(sample))

    fun high(sample: Float): Float = highPass.process(sample)
}

private class Biquad(
    private val b0: Double,
    private val b1: Double,
    private val b2: Double,
    private val a1: Double,
    private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Float): Float {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y.toFloat()
    }

    companion object {
        fun lowpass(sampleRate: Int, freq: Double): Biquad = design(sampleRate, freq, highpass = false)

        fun highpass(sampleRate: Int, freq: Double): Biquad = design(sampleRate, freq, highpass = true)

        private fun design(sampleRate: Int, freq: Double, highpass: Boolean): Biquad {
            val rate = sampleRate.coerceAtLeast(8_000)
            val cut = freq.coerceIn(20.0, rate * 0.45)
            val w0 = 2.0 * PI * cut / rate
            val cosine = cos(w0)
            val alpha = sin(w0) / (2.0 * (1.0 / sqrt(2.0)))
            val b0: Double
            val b1: Double
            val b2: Double
            if (highpass) {
                b0 = (1.0 + cosine) / 2.0
                b1 = -(1.0 + cosine)
                b2 = (1.0 + cosine) / 2.0
            } else {
                b0 = (1.0 - cosine) / 2.0
                b1 = 1.0 - cosine
                b2 = (1.0 - cosine) / 2.0
            }
            val a0 = 1.0 + alpha
            return Biquad(
                b0 / a0,
                b1 / a0,
                b2 / a0,
                (-2.0 * cosine) / a0,
                (1.0 - alpha) / a0,
            )
        }
    }
}

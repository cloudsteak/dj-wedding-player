package app.weddingcue.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One RBJ biquad. Two in series make a Linkwitz–Riley 4th-order band edge. */
class Biquad(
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
            val raw0: Double
            val raw1: Double
            val raw2: Double
            if (highpass) {
                raw0 = (1.0 + cosine) / 2.0
                raw1 = -(1.0 + cosine)
                raw2 = (1.0 + cosine) / 2.0
            } else {
                raw0 = (1.0 - cosine) / 2.0
                raw1 = 1.0 - cosine
                raw2 = (1.0 - cosine) / 2.0
            }
            val a0 = 1.0 + alpha
            return Biquad(raw0 / a0, raw1 / a0, raw2 / a0, (-2.0 * cosine) / a0, (1.0 - alpha) / a0)
        }
    }
}

/** Linkwitz–Riley 4th order: two identical Butterworth biquads. */
class Lr4(sampleRate: Int, freq: Double, highpass: Boolean) {
    private val first = if (highpass) Biquad.highpass(sampleRate, freq) else Biquad.lowpass(sampleRate, freq)
    private val second = if (highpass) Biquad.highpass(sampleRate, freq) else Biquad.lowpass(sampleRate, freq)

    fun process(x: Float): Float = second.process(first.process(x))
}

/** Low below 200 Hz, mid up to 2 kHz, high above that. */
class BandSplit(val sampleRate: Int) {
    private val lowPass = Lr4(sampleRate, 200.0, highpass = false)
    private val midHigh = Lr4(sampleRate, 200.0, highpass = true)
    private val midLow = Lr4(sampleRate, 2_000.0, highpass = false)
    private val highPass = Lr4(sampleRate, 2_000.0, highpass = true)

    fun low(sample: Float): Float = lowPass.process(sample)

    fun mid(sample: Float): Float = midLow.process(midHigh.process(sample))

    fun high(sample: Float): Float = highPass.process(sample)
}

class WaveformData(
    val sampleRate: Int,
    val samplesPerBucket: Int,
    val levels: List<ByteArray>,
) {
    val bucketMs: Double get() = samplesPerBucket * 1000.0 / sampleRate.coerceAtLeast(1)

    fun bucketCount(level: Int): Int = levels[level].size / CHANNELS

    fun peak(level: Int, index: Int): Float = decode(levels[level][index * CHANNELS])

    fun low(level: Int, index: Int): Float = decode(levels[level][index * CHANNELS + 1])

    fun mid(level: Int, index: Int): Float = decode(levels[level][index * CHANNELS + 2])

    fun high(level: Int, index: Int): Float = decode(levels[level][index * CHANNELS + 3])

    private fun decode(byte: Byte): Float {
        val unit = (byte.toInt() and 0xFF) / 255f
        return unit * unit
    }

    companion object {
        const val CHANNELS = 4
        const val MAGIC = "WCWF"
        const val FORMAT_VERSION = 2
    }
}

/** 150 buckets per second, from the sample index, not from a guessed duration. */
class WaveformBuckets(val sampleRate: Int) {
    val samplesPerBucket: Int = (sampleRate / 150).coerceAtLeast(1)
    private val peaks = ArrayList<Float>()
    private val lowEnergy = ArrayList<Double>()
    private val midEnergy = ArrayList<Double>()
    private val highEnergy = ArrayList<Double>()
    private val counts = ArrayList<Int>()
    private var count = 0
    private var peak = 0f
    private var lowSq = 0.0
    private var midSq = 0.0
    private var highSq = 0.0

    fun push(sample: Float, low: Float, mid: Float, high: Float) {
        val loud = abs(sample)
        if (loud > peak) peak = loud
        lowSq += (low * low).toDouble()
        midSq += (mid * mid).toDouble()
        highSq += (high * high).toDouble()
        count++
        if (count >= samplesPerBucket) flush()
    }

    fun finish(): WaveformData {
        if (count > 0) flush()
        return WaveformAnalysis.pack(sampleRate, samplesPerBucket, peaks, lowEnergy, midEnergy, highEnergy, counts)
    }

    private fun flush() {
        val n = count.coerceAtLeast(1)
        peaks += peak
        lowEnergy += lowSq / n
        midEnergy += midSq / n
        highEnergy += highSq / n
        counts += count
        count = 0
        peak = 0f
        lowSq = 0.0
        midSq = 0.0
        highSq = 0.0
    }
}

object WaveformAnalysis {
    fun bucketOf(sampleIndex: Long, sampleRate: Int): Int {
        val samplesPerBucket = (sampleRate / 150).coerceAtLeast(1)
        return (sampleIndex / samplesPerBucket).toInt()
    }

    fun pack(
        sampleRate: Int,
        samplesPerBucket: Int,
        peaks: List<Float>,
        lowEnergy: List<Double>,
        midEnergy: List<Double>,
        highEnergy: List<Double>,
        counts: List<Int>,
    ): WaveformData {
        val count = peaks.size
        val peak = FloatArray(count)
        val low = FloatArray(count)
        val mid = FloatArray(count)
        val high = FloatArray(count)
        for (index in 0 until count) {
            peak[index] = peaks[index]
            low[index] = sqrt(lowEnergy[index]).toFloat()
            mid[index] = sqrt(midEnergy[index]).toFloat()
            high[index] = sqrt(highEnergy[index]).toFloat()
        }
        val level0 = interleave(
            quantize(peak),
            quantize(low),
            quantize(mid),
            quantize(high),
        )
        return WaveformData(sampleRate, samplesPerBucket, mipmaps(level0))
    }

    /** One frame is peak, low, mid, high, in that order. */
    private fun interleave(
        peak: ByteArray,
        low: ByteArray,
        mid: ByteArray,
        high: ByteArray,
    ): ByteArray {
        val frames = minOf(peak.size, low.size, mid.size, high.size)
        val out = ByteArray(frames * WaveformData.CHANNELS)
        for (index in 0 until frames) {
            val at = index * WaveformData.CHANNELS
            out[at] = peak[index]
            out[at + 1] = low[index]
            out[at + 2] = mid[index]
            out[at + 3] = high[index]
        }
        return out
    }

    fun quantize(values: FloatArray): ByteArray {
        if (values.isEmpty()) return ByteArray(0)
        val ref = percentile(values, 0.995f).coerceAtLeast(1e-8f)
        return ByteArray(values.size) { index ->
            val unit = min(1f, values[index] / ref)
            (255f * sqrt(unit)).roundToInt().coerceIn(0, 255).toByte()
        }
    }

    fun percentile(values: FloatArray, fraction: Float): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.copyOf()
        sorted.sort()
        val index = ((sorted.size - 1) * fraction).roundToInt().coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }

    fun mipmaps(level0: ByteArray): List<ByteArray> {
        val levels = ArrayList<ByteArray>()
        var current = level0
        levels += current
        while (current.size / WaveformData.CHANNELS > 1024) {
            current = downsample(current)
            levels += current
        }
        return levels
    }

    fun downsample(level: ByteArray): ByteArray {
        val frames = level.size / WaveformData.CHANNELS
        val nextFrames = (frames + 1) / 2
        val out = ByteArray(nextFrames * WaveformData.CHANNELS)
        for (frame in 0 until nextFrames) {
            val left = frame * 2
            val right = min(left + 1, frames - 1)
            for (channel in 0 until WaveformData.CHANNELS) {
                val a = level[left * WaveformData.CHANNELS + channel].toInt() and 0xFF
                val b = level[right * WaveformData.CHANNELS + channel].toInt() and 0xFF
                out[frame * WaveformData.CHANNELS + channel] = max(a, b).toByte()
            }
        }
        return out
    }

    fun encode(data: WaveformData): ByteArray {
        val payload = data.levels.sumOf { it.size }
        val buffer = ByteBuffer.allocate(20 + payload).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(WaveformData.MAGIC.toByteArray(Charsets.US_ASCII))
        buffer.putShort(WaveformData.FORMAT_VERSION.toShort())
        buffer.putInt(data.sampleRate)
        buffer.putInt(data.samplesPerBucket)
        buffer.putInt(data.bucketCount(0))
        buffer.put(data.levels.size.toByte())
        buffer.put(WaveformData.CHANNELS.toByte())
        data.levels.forEach { buffer.put(it) }
        return buffer.array()
    }

    fun decode(bytes: ByteArray): WaveformData? {
        if (bytes.size < 20) return null
        if (bytes[0] != 'W'.code.toByte() || bytes[1] != 'C'.code.toByte() ||
            bytes[2] != 'W'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) {
            return null
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(4)
        val version = buffer.short.toInt()
        if (version != WaveformData.FORMAT_VERSION) return null
        val sampleRate = buffer.int
        val samplesPerBucket = buffer.int
        val bucketCount = buffer.int
        val levelCount = buffer.get().toInt() and 0xFF
        val channels = buffer.get().toInt() and 0xFF
        if (sampleRate <= 0 || samplesPerBucket <= 0 || bucketCount < 0 || channels != WaveformData.CHANNELS) return null
        val levels = ArrayList<ByteArray>(levelCount)
        var frames = bucketCount
        repeat(levelCount) {
            val size = frames * channels
            if (buffer.remaining() < size) return null
            val level = ByteArray(size)
            buffer.get(level)
            levels += level
            frames = (frames + 1) / 2
        }
        if (levels.isEmpty()) return null
        return WaveformData(sampleRate, samplesPerBucket, levels)
    }

    fun mipmapLevel(windowMs: Double, bucketMs: Double, heightPx: Float, levelCount: Int): Int {
        if (bucketMs <= 0.0 || heightPx <= 1f || levelCount <= 1) return 0
        val bucketsPerPx = (windowMs / bucketMs) / heightPx
        return floor(log2(max(1.0, bucketsPerPx / 2.0))).toInt().coerceIn(0, levelCount - 1)
    }

    fun yFor(
        timeMs: Double,
        positionMs: Double,
        windowMs: Double,
        heightPx: Float,
        anchor: Float = 0.5f,
    ): Float {
        val span = windowMs.coerceAtLeast(1.0)
        return (heightPx * (anchor + (timeMs - positionMs) / span)).toFloat()
    }

    fun timeFor(
        y: Float,
        positionMs: Double,
        windowMs: Double,
        heightPx: Float,
        anchor: Float = 0.5f,
    ): Double {
        val span = windowMs.coerceAtLeast(1.0)
        if (heightPx <= 0f) return positionMs
        return positionMs + (y / heightPx - anchor) * span
    }

    data class Rgb(val red: Float, val green: Float, val blue: Float)

    fun rgbColor(low: Float, mid: Float, high: Float): Rgb {
        val red = low.coerceIn(0f, 1f).pow(2.2f)
        val green = (mid.coerceIn(0f, 1f) * 0.8f).pow(2.2f)
        val blue = (high.coerceIn(0f, 1f) * 1.3f).pow(2.2f)
        val scale = max(max(red, green), max(blue, 1e-6f))
        return Rgb(
            (40f + 215f * red / scale) / 255f,
            (40f + 215f * green / scale) / 255f,
            (40f + 215f * blue / scale) / 255f,
        )
    }

    /**
     * Keep quiet passages visible. A hard floor made those parts look empty
     * even when the file still has a small peak there.
     */
    fun displayLevel(value: Float): Float {
        val x = value.coerceIn(0f, 1f)
        if (x <= 0f) return 0f
        return x.pow(0.85f)
    }

    fun bandHalfWidth(value: Float, width: Float, fraction: Float): Float =
        displayLevel(value) * width * fraction * (WAVE_HALF / 0.47f)

    fun rgbHalfWidth(peak: Float, width: Float): Float =
        displayLevel(peak) * width * WAVE_HALF

    const val WAVE_HALF = 0.40f

    data class BandSample(val low: Float, val mid: Float, val high: Float, val peak: Float)

    /** Max of the buckets that fall in [fromMs, toMs] on the chosen mipmap level. */
    fun maxBetween(data: WaveformData, level: Int, fromMs: Double, toMs: Double): BandSample {
        val safeLevel = level.coerceIn(0, data.levels.lastIndex)
        val count = data.bucketCount(safeLevel)
        if (count == 0) return BandSample(0f, 0f, 0f, 0f)
        val bucketMs = data.bucketMs * (1 shl safeLevel)
        val start = (min(fromMs, toMs) / bucketMs).toInt().coerceIn(0, count - 1)
        val end = (max(fromMs, toMs) / bucketMs).toInt().coerceIn(start, count - 1)
        var low = 0f
        var mid = 0f
        var high = 0f
        var peak = 0f
        for (index in start..end) {
            low = max(low, data.low(safeLevel, index))
            mid = max(mid, data.mid(safeLevel, index))
            high = max(high, data.high(safeLevel, index))
            peak = max(peak, data.peak(safeLevel, index))
        }
        return BandSample(low, mid, high, peak)
    }
}

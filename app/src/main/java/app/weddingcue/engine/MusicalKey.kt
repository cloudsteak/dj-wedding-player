package app.weddingcue.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.round
import kotlin.math.sin

/**
 * Letter key from a chroma profile (Krumhansl). Empty string means the file
 * had too little pitched sound to name a key.
 */
internal object MusicalKey {
    private const val FRAME = 2048
    private val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val major = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
    private val minor = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)

    class Collector {
        private val chroma = FloatArray(12)
        private val frame = FloatArray(FRAME)
        private var fill = 0
        private var skip = 0
        private var stride = 4

        fun push(sample: Float, sampleRate: Int) {
            stride = (sampleRate / 11_025).coerceAtLeast(1)
            skip++
            if (skip < stride) return
            skip = 0
            frame[fill++] = sample
            if (fill < FRAME) return
            addFrame(frame, sampleRate / stride, chroma)
            fill = 0
        }

        fun finish(): String = fromChroma(chroma)
    }

    fun fromChroma(chroma: FloatArray): String {
        var energy = 0f
        for (value in chroma) energy += value
        if (energy < 1e-3f) return ""
        val centered = FloatArray(12)
        val mean = energy / 12f
        for (index in chroma.indices) centered[index] = chroma[index] - mean
        var best = Float.NEGATIVE_INFINITY
        var name = ""
        for (root in 0 until 12) {
            val majorScore = correlate(centered, major, root)
            val minorScore = correlate(centered, minor, root)
            if (majorScore > best) {
                best = majorScore
                name = names[root]
            }
            if (minorScore > best) {
                best = minorScore
                name = names[root] + "m"
            }
        }
        return name
    }

    private fun correlate(chroma: FloatArray, profile: FloatArray, root: Int): Float {
        var profileMean = 0f
        for (value in profile) profileMean += value
        profileMean /= profile.size
        var score = 0f
        for (index in profile.indices) {
            score += chroma[(index + root) % 12] * (profile[index] - profileMean)
        }
        return score
    }

    private fun addFrame(frame: FloatArray, rate: Int, chroma: FloatArray) {
        val real = FloatArray(FRAME)
        val imag = FloatArray(FRAME)
        for (index in frame.indices) {
            val window = (0.5 * (1.0 - cos(2.0 * PI * index / (FRAME - 1)))).toFloat()
            real[index] = frame[index] * window
        }
        fft(real, imag)
        val limit = FRAME / 2
        for (bin in 1 until limit) {
            val freq = bin * rate.toDouble() / FRAME
            if (freq < 60.0 || freq > 2000.0) continue
            val midi = 69.0 + 12.0 * ln(freq / 440.0) / ln(2.0)
            var pitchClass = round(midi).toInt() % 12
            if (pitchClass < 0) pitchClass += 12
            chroma[pitchClass] += hypot(real[bin].toDouble(), imag[bin].toDouble()).toFloat()
        }
    }

    private fun fft(real: FloatArray, imag: FloatArray) {
        val count = real.size
        var reversed = 0
        for (index in 1 until count) {
            var bit = count shr 1
            while (reversed and bit != 0) {
                reversed = reversed xor bit
                bit = bit shr 1
            }
            reversed = reversed xor bit
            if (index < reversed) {
                val swapReal = real[index]
                real[index] = real[reversed]
                real[reversed] = swapReal
                val swapImag = imag[index]
                imag[index] = imag[reversed]
                imag[reversed] = swapImag
            }
        }
        var length = 2
        while (length <= count) {
            val angle = -2.0 * PI / length
            val stepReal = cos(angle).toFloat()
            val stepImag = sin(angle).toFloat()
            var start = 0
            while (start < count) {
                var twiddleReal = 1f
                var twiddleImag = 0f
                val half = length / 2
                for (offset in 0 until half) {
                    val evenReal = real[start + offset]
                    val evenImag = imag[start + offset]
                    val oddIndex = start + offset + half
                    val oddReal = real[oddIndex] * twiddleReal - imag[oddIndex] * twiddleImag
                    val oddImag = real[oddIndex] * twiddleImag + imag[oddIndex] * twiddleReal
                    real[start + offset] = evenReal + oddReal
                    imag[start + offset] = evenImag + oddImag
                    real[oddIndex] = evenReal - oddReal
                    imag[oddIndex] = evenImag - oddImag
                    val nextReal = twiddleReal * stepReal - twiddleImag * stepImag
                    twiddleImag = twiddleReal * stepImag + twiddleImag * stepReal
                    twiddleReal = nextReal
                }
                start += length
            }
            length = length shl 1
        }
    }
}

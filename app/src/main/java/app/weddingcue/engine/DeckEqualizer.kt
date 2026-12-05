package app.weddingcue.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Three-band EQ on the decoded audio, so Hi, Mid and Low affect every output.
 * The Android effect engine is skipped by USB and Bluetooth, and it often never
 * attaches to the player session.
 */
@OptIn(UnstableApi::class)
internal class DeckEqualizer : BaseAudioProcessor() {
    @Volatile private var lowKnob = 0f
    @Volatile private var midKnob = 0f
    @Volatile private var highKnob = 0f
    @Volatile private var rate = 0

    @Volatile private var low = Biquad.FLAT
    @Volatile private var mid = Biquad.FLAT
    @Volatile private var high = Biquad.FLAT

    private var channels = 0
    private var encoding = C.ENCODING_INVALID
    private var state = FloatArray(0)

    fun setBands(hi: Float, mid: Float, low: Float) {
        highKnob = hi
        midKnob = mid
        lowKnob = low
        publish()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val handled = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!handled || inputAudioFormat.channelCount <= 0 || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        rate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        state = FloatArray(channels * 12)
        publish()
        return inputAudioFormat
    }

    override fun onFlush() {
        state.fill(0f)
    }

    override fun onReset() {
        state = FloatArray(0)
        channels = 0
        rate = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channelCount = channels
        if (channelCount <= 0 || !inputBuffer.hasRemaining()) return
        val lowBand = low
        val midBand = mid
        val highBand = high
        val frameBytes = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val frames = inputBuffer.remaining() / (frameBytes * channelCount)
        if (frames <= 0) return
        val output = replaceOutputBuffer(frames * frameBytes * channelCount)
        val delays = state
        repeat(frames) {
            for (channel in 0 until channelCount) {
                val origin = channel * 12
                val sample = if (encoding == C.ENCODING_PCM_FLOAT) {
                    inputBuffer.float
                } else {
                    inputBuffer.short / 32768f
                }
                val shaped = highBand.process(
                    midBand.process(lowBand.process(sample, delays, origin), delays, origin + 4),
                    delays,
                    origin + 8,
                )
                val clipped = shaped.coerceIn(-1f, 1f)
                if (encoding == C.ENCODING_PCM_FLOAT) {
                    output.putFloat(clipped)
                } else {
                    output.putShort((clipped * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }
        if (inputBuffer.hasRemaining()) inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    private fun publish() {
        val sampleRate = rate
        if (sampleRate <= 0) return
        low = Biquad.shelf(lowKnob, sampleRate, 180f, highShelf = false)
        mid = Biquad.peak(midKnob, sampleRate, 1_000f)
        high = Biquad.shelf(highKnob, sampleRate, 4_000f, highShelf = true)
    }

    private class Biquad(
        val b0: Float,
        val b1: Float,
        val b2: Float,
        val a1: Float,
        val a2: Float,
    ) {
        fun process(sample: Float, state: FloatArray, offset: Int): Float {
            val y = b0 * sample + b1 * state[offset] + b2 * state[offset + 1] - a1 * state[offset + 2] - a2 * state[offset + 3]
            state[offset + 1] = state[offset]
            state[offset] = sample
            state[offset + 3] = state[offset + 2]
            state[offset + 2] = y
            return y
        }

        companion object {
            val FLAT = Biquad(1f, 0f, 0f, 0f, 0f)

            fun peak(knob: Float, sampleRate: Int, frequency: Float): Biquad {
                val db = knob.coerceIn(-1f, 1f) * 12f
                if (kotlin.math.abs(db) < 0.05f) return FLAT
                val limited = frequency.coerceIn(30f, sampleRate * 0.45f)
                val a = 10f.pow(db / 40f)
                val w0 = (2.0 * PI * limited / sampleRate).toFloat()
                val alpha = sin(w0) / (2f * 0.8f)
                val cos0 = cos(w0)
                val b0 = 1f + alpha * a
                val b1 = -2f * cos0
                val b2 = 1f - alpha * a
                val a0 = 1f + alpha / a
                val a1 = -2f * cos0
                val a2 = 1f - alpha / a
                return normalized(b0, b1, b2, a0, a1, a2)
            }

            fun shelf(knob: Float, sampleRate: Int, frequency: Float, highShelf: Boolean): Biquad {
                val db = knob.coerceIn(-1f, 1f) * 12f
                if (kotlin.math.abs(db) < 0.05f) return FLAT
                val limited = frequency.coerceIn(30f, sampleRate * 0.45f)
                val a = 10f.pow(db / 40f)
                val w0 = (2.0 * PI * limited / sampleRate).toFloat()
                val cos0 = cos(w0)
                val sin0 = sin(w0)
                val alpha = sin0 / 2f * sqrt(2f)
                val sqrtA = sqrt(a)
                val twoSqrtAAlpha = 2f * sqrtA * alpha
                val aPlus = a + 1f
                val aMinus = a - 1f
                val b0: Float
                val b1: Float
                val b2: Float
                val a0: Float
                val a1: Float
                val a2: Float
                if (highShelf) {
                    b0 = a * (aPlus + aMinus * cos0 + twoSqrtAAlpha)
                    b1 = -2f * a * (aMinus + aPlus * cos0)
                    b2 = a * (aPlus + aMinus * cos0 - twoSqrtAAlpha)
                    a0 = aPlus - aMinus * cos0 + twoSqrtAAlpha
                    a1 = 2f * (aMinus - aPlus * cos0)
                    a2 = aPlus - aMinus * cos0 - twoSqrtAAlpha
                } else {
                    b0 = a * (aPlus - aMinus * cos0 + twoSqrtAAlpha)
                    b1 = 2f * a * (aMinus - aPlus * cos0)
                    b2 = a * (aPlus - aMinus * cos0 - twoSqrtAAlpha)
                    a0 = aPlus + aMinus * cos0 + twoSqrtAAlpha
                    a1 = -2f * (aMinus + aPlus * cos0)
                    a2 = aPlus + aMinus * cos0 - twoSqrtAAlpha
                }
                return normalized(b0, b1, b2, a0, a1, a2)
            }

            private fun normalized(b0: Float, b1: Float, b2: Float, a0: Float, a1: Float, a2: Float): Biquad {
                if (a0 == 0f) return FLAT
                return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            }
        }
    }
}

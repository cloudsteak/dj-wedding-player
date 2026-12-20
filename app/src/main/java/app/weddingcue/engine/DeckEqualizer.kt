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
    @Volatile private var isolator = false
    @Volatile private var clearState = false
    @Volatile private var lowGain = 1f
    @Volatile private var midGain = 1f
    @Volatile private var highGain = 1f
    @Volatile private var lowSplitLp = Biquad.FLAT
    @Volatile private var lowSplitHp = Biquad.FLAT
    @Volatile private var highSplitLp = Biquad.FLAT
    @Volatile private var highSplitHp = Biquad.FLAT

    private var channels = 0
    private var encoding = C.ENCODING_INVALID
    private var state = FloatArray(0)

    fun setBands(hi: Float, mid: Float, low: Float) {
        highKnob = hi.coerceIn(-1f, 1f)
        midKnob = mid.coerceIn(-1f, 1f)
        lowKnob = low.coerceIn(-1f, 1f)
        // Gains do not need a sample rate — keep them live even between configures.
        lowGain = EqCurve.isolatorGain(lowKnob)
        midGain = EqCurve.isolatorGain(midKnob)
        highGain = EqCurve.isolatorGain(highKnob)
        publish()
    }

    fun setIsolator(enabled: Boolean) {
        if (isolator == enabled) return
        isolator = enabled
        clearState = true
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
        state = FloatArray(channels * STATE_PER_CHANNEL)
        publish()
        return inputAudioFormat
    }

    override fun onFlush() {
        state.fill(0f)
    }

    override fun onReset() {
        state = FloatArray(0)
        channels = 0
        // Keep the last sample rate so band changes still rebuild filters if
        // configure is delayed after a reset between tracks.
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channelCount = channels
        if (channelCount <= 0 || !inputBuffer.hasRemaining()) return
        val split = isolator
        val lowBand = low
        val midBand = mid
        val highBand = high
        val bassLp = lowSplitLp
        val bassHp = lowSplitHp
        val midLp = highSplitLp
        val trebleHp = highSplitHp
        val bassGain = lowGain
        val middleGain = midGain
        val trebleGain = highGain
        val frameBytes = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val frames = inputBuffer.remaining() / (frameBytes * channelCount)
        if (frames <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        if (clearState) {
            state.fill(0f)
            clearState = false
        }
        val output = replaceOutputBuffer(frames * frameBytes * channelCount)
        val delays = state
        repeat(frames) {
            for (channel in 0 until channelCount) {
                val origin = channel * STATE_PER_CHANNEL
                val sample = if (encoding == C.ENCODING_PCM_FLOAT) {
                    inputBuffer.float
                } else {
                    inputBuffer.short / 32768f
                }
                val shaped = if (split) {
                    // Each band is its own filter. Subtracting the bass from the
                    // original left the bass inside Mid, so Low only moved when
                    // Mid was turned down as well.
                    val bass = bassLp.process(bassLp.process(sample, delays, origin), delays, origin + 4)
                    val rest = bassHp.process(bassHp.process(sample, delays, origin + 8), delays, origin + 12)
                    val middle = midLp.process(midLp.process(rest, delays, origin + 16), delays, origin + 20)
                    val treble = trebleHp.process(trebleHp.process(rest, delays, origin + 24), delays, origin + 28)
                    bassGain * bass + middleGain * middle + trebleGain * treble
                } else {
                    highBand.process(
                        midBand.process(lowBand.process(sample, delays, origin), delays, origin + 4),
                        delays,
                        origin + 8,
                    )
                }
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
        // Wider/higher Low shelf so tablet speakers and small PAs still hear it.
        low = Biquad.shelf(EqCurve.db(lowKnob), sampleRate, LOW_SHELF_HZ, highShelf = false)
        mid = Biquad.peak(EqCurve.db(midKnob), sampleRate, 1_000f)
        high = Biquad.shelf(EqCurve.db(highKnob), sampleRate, 4_000f, highShelf = true)
        lowGain = EqCurve.isolatorGain(lowKnob)
        midGain = EqCurve.isolatorGain(midKnob)
        highGain = EqCurve.isolatorGain(highKnob)
        lowSplitLp = Biquad.lowpass(sampleRate, LOW_CROSSOVER_HZ)
        lowSplitHp = Biquad.highpass(sampleRate, LOW_CROSSOVER_HZ)
        highSplitLp = Biquad.lowpass(sampleRate, HIGH_CROSSOVER_HZ)
        highSplitHp = Biquad.highpass(sampleRate, HIGH_CROSSOVER_HZ)
    }

    companion object {
        private const val STATE_PER_CHANNEL = 32
        /** DJ-style Low band — owns kick/body, not only sub-bass. */
        private const val LOW_CROSSOVER_HZ = 310f
        private const val LOW_SHELF_HZ = 280f
        private const val HIGH_CROSSOVER_HZ = 4_000f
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

            fun peak(db: Float, sampleRate: Int, frequency: Float): Biquad {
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

            fun shelf(db: Float, sampleRate: Int, frequency: Float, highShelf: Boolean): Biquad {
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

            fun lowpass(sampleRate: Int, frequency: Float): Biquad = crossover(sampleRate, frequency, highpass = false)

            fun highpass(sampleRate: Int, frequency: Float): Biquad = crossover(sampleRate, frequency, highpass = true)

            private fun crossover(sampleRate: Int, frequency: Float, highpass: Boolean): Biquad {
                val limited = frequency.coerceIn(30f, sampleRate * 0.45f)
                val w0 = (2.0 * PI * limited / sampleRate).toFloat()
                val cos0 = cos(w0)
                val alpha = sin(w0) / sqrt(2f)
                val b0: Float
                val b1: Float
                val b2: Float
                if (highpass) {
                    b0 = (1f + cos0) / 2f
                    b1 = -(1f + cos0)
                    b2 = (1f + cos0) / 2f
                } else {
                    b0 = (1f - cos0) / 2f
                    b1 = 1f - cos0
                    b2 = (1f - cos0) / 2f
                }
                return normalized(b0, b1, b2, 1f + alpha, -2f * cos0, 1f - alpha)
            }

            private fun normalized(b0: Float, b1: Float, b2: Float, a0: Float, a1: Float, a2: Float): Biquad {
                if (a0 == 0f) return FLAT
                return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            }
        }
    }
}

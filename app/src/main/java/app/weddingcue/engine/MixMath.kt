package app.weddingcue.engine

import app.weddingcue.model.CrossfaderCurve
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow

/**
 * Mixer math for WeddingCue.
 * Playback speed is never an input or an output.
 */
object MixMath {
    const val MAX_CUES = 8
    const val OVERLAP_MIN = 0
    const val OVERLAP_MAX = 30
    const val DEFAULT_OVERLAP = 8
    const val DEFAULT_MASTER = 0.75f
    const val AUTO_GAIN_DB_MIN = -18
    const val AUTO_GAIN_DB_MAX = -6
    const val DEFAULT_AUTO_GAIN_DB = -12
    /** Original default. Stored −6 dB is moved to the current default once. */
    const val LEGACY_AUTO_GAIN_DB = -6
    /** Earlier quieter default. Stored −14 dB is moved to the current default once. */
    const val PREVIOUS_QUIET_AUTO_GAIN_DB = -14
    /** Previous 3 dB step. Stored −9 dB is moved to −12 dB once. */
    const val PREVIOUS_STEP_AUTO_GAIN_DB = -9

    fun clampAutoGainDb(db: Int): Int = db.coerceIn(AUTO_GAIN_DB_MIN, AUTO_GAIN_DB_MAX)

    fun clampOverlap(seconds: Int): Int = seconds.coerceIn(OVERLAP_MIN, OVERLAP_MAX)

    fun canAddCue(existing: Int): Boolean = existing < MAX_CUES

    fun nextFreeSlot(occupied: Set<Int>): Int? =
        (0 until MAX_CUES).firstOrNull { it !in occupied }

    /**
     * Position 0 is full A, position 1 is full B.
     * Every curve is full (1) at the center for both decks.
     */
    fun crossfadeGain(
        deckA: Boolean,
        position: Float,
        curve: CrossfaderCurve = CrossfaderCurve.SLOW_FADE,
    ): Float {
        val x = position.coerceIn(0f, 1f)
        val aFullUntil = when (curve) {
            CrossfaderCurve.SLOW_FADE -> 0.58f
            CrossfaderCurve.SLOW_CUT -> 0.74f
            CrossfaderCurve.FAST_CUT -> 0.90f
            CrossfaderCurve.TRANSITION -> 0.62f
        }
        return if (deckA) {
            channelGain(x, fullUntil = aFullUntil, curve = curve)
        } else {
            channelGain(1f - x, fullUntil = aFullUntil, curve = curve)
        }
    }

    private fun channelGain(x: Float, fullUntil: Float, curve: CrossfaderCurve): Float {
        if (x <= fullUntil) return 1f
        if (fullUntil >= 1f) return 1f
        val t = ((x - fullUntil) / (1f - fullUntil)).coerceIn(0f, 1f)
        return when (curve) {
            CrossfaderCurve.SLOW_FADE -> cosineDown(t)
            CrossfaderCurve.TRANSITION -> cosineDown(t)
            CrossfaderCurve.SLOW_CUT -> (1f - t).pow(1.7f)
            CrossfaderCurve.FAST_CUT -> (1f - t).pow(3.2f)
        }
    }

    private fun cosineDown(t: Float): Float = ((cos(t * PI) + 1.0) / 2.0).toFloat()

    /**
     * Manual play on the only loaded deck should be heard. A crossfader left
     * on the empty side would otherwise mute the master while the channel meter
     * still moves.
     */
    fun manualPlayNeedsOpenCrossfader(
        deckA: Boolean,
        crossfader: Float,
        curve: CrossfaderCurve,
        otherLoaded: Boolean,
        otherPlaying: Boolean,
    ): Boolean {
        if (otherLoaded || otherPlaying) return false
        return crossfadeGain(deckA, crossfader, curve) < 0.999f
    }

    fun knobToLinear(knob: Float): Float {
        val db = (knob.coerceIn(0f, 1f) * 24f) - 12f
        return 10.0.pow(db / 20.0).toFloat()
    }

    fun linearToKnob(linear: Float): Float {
        val safe = linear.coerceIn(0.25f, 4f).toDouble()
        val db = (ln(safe) / ln(10.0) * 20.0).toFloat()
        return ((db + 12f) / 24f).coerceIn(0f, 1f)
    }

    /**
     * One-shot loudness match. Quiet tracks are boosted, hot tracks are cut.
     * [rms] is the loudest section of the song. [targetDb] is that level,
     * from −6 dBFS down to −18 dBFS. −12 is the start.
     */
    fun autoGainLinear(rms: Float, targetDb: Int = DEFAULT_AUTO_GAIN_DB): Float {
        if (rms <= 0.0001f) return 1f
        val target = 10.0.pow(clampAutoGainDb(targetDb) / 20.0).toFloat()
        return (target / rms).coerceIn(0.25f, 4f)
    }

    /** −1 dBFS. Auto-gain boosts may not push the stored peak above this. */
    const val PEAK_CEILING = 0.8913f

    /** Strictly below full scale so `peak * trim` stays ≤ 1.0 in float. */
    const val PEAK_NO_CLIP = 0.9999f

    /** Linear peak from the native load-time peak dBFS. Null if the scan had no peak. */
    fun peakFromDb(peakDb: Float): Float? {
        if (!peakDb.isFinite() || peakDb <= -99f) return null
        return 10.0.pow(peakDb / 20.0).toFloat()
    }

    /**
     * Peak-aware auto-gain trim.
     *
     * Auto gain off returns 1. A missing, NaN, or negative [peak] never boosts
     * ([loudnessTrim] is limited to ≤ 1). Peak 0 is silence and keeps the
     * loudness trim. Otherwise the loudness trim is kept, then capped so
     * `peak * trim` stays at or below [PEAK_CEILING]. If the peak at trim 1
     * already exceeds that ceiling, the cap is [PEAK_NO_CLIP] instead of 1.0,
     * so a hot track is turned down only as far as needed to stay strictly
     * inside full scale.
     */
    fun peakAwareTrim(loudnessTrim: Float, peak: Float?, autoGainOn: Boolean): PeakAwareTrim {
        if (!autoGainOn) return PeakAwareTrim(1f, false)
        val loudness = when {
            !loudnessTrim.isFinite() || loudnessTrim < 0f -> 1f
            else -> loudnessTrim
        }
        if (peak == null || !peak.isFinite() || peak < 0f) {
            val trim = loudness.coerceAtMost(1f)
            return PeakAwareTrim(trim, trim + 1e-6f < loudness)
        }
        if (peak == 0f) return PeakAwareTrim(loudness, false)
        val maxTrim = if (peak <= PEAK_CEILING) PEAK_CEILING / peak else PEAK_NO_CLIP / peak
        val trim = loudness.coerceAtMost(maxTrim)
        return PeakAwareTrim(trim, trim + 1e-6f < loudness)
    }

    /** Bottom of the channel meter. Full scale, 0 dBFS, is the top. */
    const val METER_FLOOR_DB = -48f

    /** Linear amplitude to dBFS. Silence reads as the meter floor. */
    fun amplitudeDb(amplitude: Float): Float {
        if (amplitude <= 0.00001f) return METER_FLOOR_DB
        return (20.0 * kotlin.math.log10(amplitude.toDouble())).toFloat()
    }

    /** dBFS to meter position. −48 dB is empty, 0 dBFS is full, linear in dB. */
    fun meterPosition(db: Float): Float =
        ((db - METER_FLOOR_DB) / (0f - METER_FLOOR_DB)).coerceIn(0f, 1f)

    /** Channel meter position for a linear RMS or sample peak after trim gain. */
    fun meterFromAmplitude(amplitude: Float): Float = meterPosition(amplitudeDb(amplitude))

    /**
     * Channel meter. [rms] is the live loudness after trim gain.
     * The auto-gain target reads as full scale, so matched songs meet at the top.
     */
    fun meterFromLoudness(rms: Float, targetDb: Int = DEFAULT_AUTO_GAIN_DB): Float {
        val target = 10.0.pow(clampAutoGainDb(targetDb) / 20.0).toFloat()
        if (target <= 0.0001f) return 0f
        return (rms / target).coerceIn(0f, 1f)
    }

    const val LOUDNESS_WINDOW_MS = 3_000
    /** 3: whole-track peak stored with loudness. Older libraries are remeasured. */
    const val LOUDNESS_VERSION = 3
}

/** Result of [MixMath.peakAwareTrim]. [peakCapped] is true when the peak rule lowered the trim. */
data class PeakAwareTrim(
    val trim: Float,
    val peakCapped: Boolean,
)

/** Loudest sliding window of a song, used so auto gain matches the peak section. */
class LoudestWindow(windowSamples: Int) {
    private val window = windowSamples.coerceAtLeast(1)
    private val ring = FloatArray(window)
    private var filled = 0
    private var index = 0
    private var sumSq = 0.0
    var loudestRms: Float = 0f
        private set

    fun push(sample: Float) {
        val sq = (sample * sample).toDouble()
        if (filled < window) {
            ring[filled] = sample
            sumSq += sq
            filled++
            if (filled == window) consider()
            return
        }
        val old = ring[index]
        sumSq += sq - (old * old).toDouble()
        ring[index] = sample
        index = (index + 1) % window
        consider()
    }

    fun finish(): Float {
        if (filled in 1 until window) consider(filled)
        return loudestRms
    }

    private fun consider(count: Int = window) {
        if (count <= 0) return
        val rms = kotlin.math.sqrt((sumSq / count).coerceAtLeast(0.0)).toFloat()
        if (rms > loudestRms) loudestRms = rms
    }
}

package app.weddingcue.engine

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Mixer math for WeddingCue.
 * The crossfader has one fixed linear law. There is no curve choice.
 * Playback speed is never an input or an output.
 */
object MixMath {
    const val MAX_CUES = 8
    const val OVERLAP_MIN = 0
    const val OVERLAP_MAX = 30
    const val DEFAULT_OVERLAP = 8
    const val DEFAULT_MASTER = 0.75f
    const val AUTO_GAIN_DB_MIN = -12
    const val AUTO_GAIN_DB_MAX = 0
    const val DEFAULT_AUTO_GAIN_DB = -6

    fun clampAutoGainDb(db: Int): Int = db.coerceIn(AUTO_GAIN_DB_MIN, AUTO_GAIN_DB_MAX)

    fun clampOverlap(seconds: Int): Int = seconds.coerceIn(OVERLAP_MIN, OVERLAP_MAX)

    fun canAddCue(existing: Int): Boolean = existing < MAX_CUES

    fun nextFreeSlot(occupied: Set<Int>): Int? =
        (0 until MAX_CUES).firstOrNull { it !in occupied }

    /** Position 0 is full A, position 1 is full B. The law is linear and fixed. */
    fun crossfadeGain(deckA: Boolean, position: Float): Float {
        val x = position.coerceIn(0f, 1f)
        return if (deckA) 1f - x else x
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
     * [targetDb] is the RMS level, from 0 dBFS down to −12 dBFS. −6 is the start.
     */
    fun autoGainLinear(rms: Float, targetDb: Int = DEFAULT_AUTO_GAIN_DB): Float {
        if (rms <= 0.0001f) return 1f
        val target = 10.0.pow(clampAutoGainDb(targetDb) / 20.0).toFloat()
        return (target / rms).coerceIn(0.25f, 4f)
    }

    /**
     * Split a linear gain into an ExoPlayer volume (never above 1) and a
     * LoudnessEnhancer boost in millibels for the part above unity.
     */
    fun playerVolumeAndBoostMb(
        gainLinear: Float,
        channel: Float,
        crossfade: Float,
        master: Float,
    ): Pair<Float, Int> {
        val gain = gainLinear.coerceIn(0.25f, 4f)
        val cut = if (gain < 1f) gain else 1f
        val boost = if (gain > 1f) gain else 1f
        val millibels = (ln(boost.toDouble()) / ln(10.0) * 20.0 * 100.0).roundToInt()
        val volume = (
            cut *
                channel.coerceIn(0f, 1f) *
                crossfade.coerceIn(0f, 1f) *
                master.coerceIn(0f, 1f)
            ).coerceIn(0f, 1f)
        return volume to millibels
    }
}

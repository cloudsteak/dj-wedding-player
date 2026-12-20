package app.weddingcue.engine

import kotlin.math.pow

/**
 * Hi, Mid and Low share one knob law. The middle is 0 dB.
 * Full up is +6 dB in both modes.
 * Full down is −26 dB in EQ mode, and silence in Isolator mode.
 */
object EqCurve {
    const val BOOST_DB = 6f
    const val CUT_DB = 26f

    fun db(knob: Float): Float {
        val position = knob.coerceIn(-1f, 1f)
        return if (position >= 0f) position * BOOST_DB else position * CUT_DB
    }

    fun isolatorGain(knob: Float): Float {
        val position = knob.coerceIn(-1f, 1f)
        if (position >= 0f) return 10f.pow(position * BOOST_DB / 20f)
        return (position + 1f).pow(2f)
    }
}

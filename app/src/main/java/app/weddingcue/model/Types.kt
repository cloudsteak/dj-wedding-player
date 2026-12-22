package app.weddingcue.model

import app.weddingcue.engine.WaveformData

enum class DeckId {
    A,
    B,
    ;

    fun other(): DeckId = if (this == A) B else A
}

enum class PlayMode {
    MANUAL,
    PLAYLIST,
    QUEUE,
}

enum class DeckView {
    WAVEFORM,
    DECK,
}

enum class WaveformStyle {
    RGB,
    THREE_BAND,
}

enum class PlayheadPlace {
    CENTER,
    TOP,
    ;

    fun anchor(heightPx: Float, topOffsetPx: Float): Float = when (this) {
        CENTER -> 0.5f
        TOP -> {
            if (heightPx <= 1f) 0.15f
            else (topOffsetPx / heightPx).coerceIn(0.02f, 0.45f)
        }
    }

    companion object {
        /** Used until the Low label and the channel name have been measured. */
        const val TOP_FALLBACK_OFFSET_DP = 50f
    }
}

enum class OutputKind {
    TABLET,
    JACK,
    BLUETOOTH,
    USB,
    USB_C,
}

/**
 * Multi-resolution waveform. [peaks] is the coarsest loudness, kept so older call sites
 * can tell an empty wave from a measured one.
 */
class Waveform(val data: WaveformData) {
    val peaks: ByteArray = ByteArray(data.bucketCount(data.levels.lastIndex)) { index ->
        val level = data.levels.lastIndex
        val unit = kotlin.math.sqrt(data.peak(level, index))
        (unit * 255f).toInt().coerceIn(0, 255).toByte()
    }

    fun peakAt(fraction: Float): Float {
        val level = data.levels.lastIndex
        val count = data.bucketCount(level)
        if (count == 0) return 0f
        val index = (fraction.coerceIn(0f, 1f) * (count - 1)).toInt()
        return kotlin.math.sqrt(data.peak(level, index))
    }
}

data class MixerState(
    val gainAutoA: Boolean = true,
    val gainAutoB: Boolean = true,
    val gainKnobA: Float = 0.5f,
    val gainKnobB: Float = 0.5f,
    val eqHiA: Float = 0f,
    val eqMidA: Float = 0f,
    val eqLowA: Float = 0f,
    val eqHiB: Float = 0f,
    val eqMidB: Float = 0f,
    val eqLowB: Float = 0f,
    val channelA: Float = 1f,
    val channelB: Float = 1f,
    val crossfader: Float = 0.5f,
    val master: Float = 0.75f,
)

enum class EqBand {
    HI,
    MID,
    LOW,
}

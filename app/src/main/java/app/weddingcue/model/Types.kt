package app.weddingcue.model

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

enum class OutputKind {
    TABLET,
    JACK,
    BLUETOOTH,
    USB,
    USB_C,
}

/**
 * Peak waveform. [peaks] is the loudness, 0..255.
 * [bands] is red, green, blue per bucket: bass, mid, treble. Same length as peaks times 3.
 * Shared by reference, so ticks do not copy the samples.
 */
class Waveform(val peaks: ByteArray, val bands: ByteArray? = null) {
    val hasBands: Boolean get() = bands != null && bands.size == peaks.size * 3

    fun peakAt(fraction: Float): Float {
        if (peaks.isEmpty()) return 0f
        val index = (fraction.coerceIn(0f, 1f) * (peaks.size - 1)).toInt()
        return (peaks[index].toInt() and 0xFF) / 255f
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

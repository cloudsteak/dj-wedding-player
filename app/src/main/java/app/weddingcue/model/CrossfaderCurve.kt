package app.weddingcue.model

/**
 * Crossfader response. At the center every curve keeps both decks at full level.
 * Position 0 is full A, position 1 is full B.
 */
enum class CrossfaderCurve {
    /** Wide blend: both full past the middle, then a soft roll-off. Default. */
    SLOW_FADE,

    /** Both stay full longer, then a steeper cut near the opposite end. */
    SLOW_CUT,

    /** Scratch-style: both full until near the opposite end, then a sharp cut. */
    FAST_CUT,

    /** Long transition: both full through the middle with a smooth shoulder. */
    TRANSITION,
    ;

    companion object {
        fun fromStored(name: String?): CrossfaderCurve =
            entries.firstOrNull { it.name == name } ?: SLOW_FADE
    }
}

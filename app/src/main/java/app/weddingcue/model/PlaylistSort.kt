package app.weddingcue.model

enum class PlaylistSort {
    /** User's working order — starts as date added, then whatever drag made it. */
    DEFAULT,
    /** Original addition time — never changed by drag. */
    DATE_ADDED,
    BPM,
    KEY,
    DURATION,
}

/** Stable order for harmonic / key sorting. Unknown keys go last. */
fun keySortIndex(stored: String?): Int {
    if (stored.isNullOrBlank()) return Int.MAX_VALUE
    val camelot = KeyNotation.CAMELOT.format(stored)
    val number = camelot.dropLast(1).toIntOrNull() ?: return Int.MAX_VALUE - 1
    val letter = camelot.last().uppercaseChar()
    val letterOrd = when (letter) {
        'A' -> 0
        'B' -> 1
        else -> 2
    }
    return number * 4 + letterOrd
}

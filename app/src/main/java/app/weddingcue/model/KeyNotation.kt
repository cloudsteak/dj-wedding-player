package app.weddingcue.model

enum class KeyNotation {
    CLASSIC,
    CAMELOT,
    ;

    fun format(stored: String): String {
        if (this == CLASSIC) return stored
        return WHEEL[stored] ?: stored
    }

    companion object {
        fun fromStored(name: String?): KeyNotation =
            entries.firstOrNull { it.name == name } ?: CAMELOT

        private val WHEEL = mapOf(
            "B" to "1B",
            "F#" to "2B",
            "C#" to "3B",
            "G#" to "4B",
            "D#" to "5B",
            "A#" to "6B",
            "F" to "7B",
            "C" to "8B",
            "G" to "9B",
            "D" to "10B",
            "A" to "11B",
            "E" to "12B",
            "G#m" to "1A",
            "D#m" to "2A",
            "A#m" to "3A",
            "Fm" to "4A",
            "Cm" to "5A",
            "Gm" to "6A",
            "Dm" to "7A",
            "Am" to "8A",
            "Em" to "9A",
            "Bm" to "10A",
            "F#m" to "11A",
            "C#m" to "12A",
        )
    }
}

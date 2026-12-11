package app.weddingcue.model

/** Grid size for quantized sync, in beats. */
enum class QuantizeStep {
    QUARTER,
    HALF,
    BEAT,
    ;

    val beats: Float
        get() = when (this) {
            QUARTER -> 0.25f
            HALF -> 0.5f
            BEAT -> 1f
        }

    companion object {
        fun fromStored(name: String?): QuantizeStep =
            entries.firstOrNull { it.name == name } ?: BEAT
    }
}

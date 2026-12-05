package app.weddingcue.engine

/**
 * The transport cue beside play. It is one point per song, separate from the eight pads.
 * A press while the song plays returns there and pauses.
 * A press while paused away from the point stores the current place.
 * A press while paused on the point starts playback from there, and it keeps playing.
 */
object CuePoints {
    const val MAIN_SLOT = -1
    const val TOLERANCE_MS = 50L

    enum class Press {
        ReturnAndPause,
        Set,
        Preview,
    }

    fun onPress(playing: Boolean, positionMs: Long, cueMs: Long): Press {
        if (playing) return Press.ReturnAndPause
        val distance = if (positionMs >= cueMs) positionMs - cueMs else cueMs - positionMs
        return if (distance <= TOLERANCE_MS) Press.Preview else Press.Set
    }
}

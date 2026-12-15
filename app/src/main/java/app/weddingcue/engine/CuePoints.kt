package app.weddingcue.engine

/**
 * The transport cue beside play. It is one point per song, separate from the eight pads.
 * While the song plays, a press returns there and pauses.
 * A short press while paused does not start playback. Away from the point, it stores the current place.
 * Holding the button starts playback from the cue point, including after Smart cue has moved it,
 * and the song keeps playing after release.
 */
object CuePoints {
    const val MAIN_SLOT = -1
    const val TOLERANCE_MS = 50L
    const val HOLD_MS = 200L

    enum class Press {
        ReturnAndPause,
        Set,
    }

    fun onPress(playing: Boolean): Press = if (playing) Press.ReturnAndPause else Press.Set

    /** A short release stores a new point only when the playhead is not already on it. */
    fun storesOnShortRelease(positionMs: Long, cueMs: Long): Boolean = !atCue(positionMs, cueMs)

    fun atCue(positionMs: Long, cueMs: Long): Boolean {
        val distance = if (positionMs >= cueMs) positionMs - cueMs else cueMs - positionMs
        return distance <= TOLERANCE_MS
    }
}

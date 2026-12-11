package app.weddingcue.engine

object AutoplayPlanner {
    fun firstPlayable(available: List<Boolean>): Int? =
        available.indexOfFirst { it }.takeIf { it >= 0 }

    fun nextPlayable(available: List<Boolean>, after: Int, loop: Boolean = false): Int? {
        for (index in (after + 1) until available.size) {
            if (available[index]) return index
        }
        if (!loop) return null
        return firstPlayable(available)
    }

    /** Preload the next track shortly before the overlap window opens. */
    fun shouldPreload(remainingMs: Long, overlapSec: Int): Boolean {
        if (overlapSec <= 0) return false
        return remainingMs <= overlapSec * 1000L + 2_000L
    }

    fun shouldBeginMix(remainingMs: Long, overlapSec: Int): Boolean {
        if (overlapSec <= 0) return false
        return remainingMs <= overlapSec * 1000L
    }
}

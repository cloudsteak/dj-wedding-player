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

    /** Load the next track at least 15 seconds before the mix starts. */
    fun shouldPreload(remainingMs: Long, overlapSec: Int): Boolean {
        if (overlapSec <= 0) return false
        return remainingMs <= overlapSec * 1000L + PRELOAD_LEAD_MS
    }

    const val PRELOAD_LEAD_MS = 15_000L

    fun shouldBeginMix(remainingMs: Long, overlapSec: Int): Boolean {
        if (overlapSec <= 0) return false
        return remainingMs <= overlapSec * 1000L
    }
}

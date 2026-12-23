package app.weddingcue.engine

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Keeps a native handle usable until [close] has finished destroying it.
 *
 * Callers take the read lock, so [close] waits until in-flight native calls
 * return. After close, [read] yields [neutral] and does not enter native code.
 * The audio callback never takes this lock.
 */
internal class NativeHandleGuard(initialHandle: Long) {
    private val lock = ReentrantReadWriteLock()

    @Volatile
    var handle: Long = initialHandle
        private set

    @Volatile
    var closed: Boolean = false
        private set

    fun <T> read(neutral: T, block: (Long) -> T): T = lock.read {
        val current = handle
        if (closed || current == 0L) neutral else block(current)
    }

    fun read(block: (Long) -> Unit) {
        read(Unit) { block(it) }
    }

    fun close(destroy: (Long) -> Unit) {
        lock.write {
            if (closed) return
            closed = true
            val current = handle
            handle = 0L
            if (current != 0L) destroy(current)
        }
    }
}

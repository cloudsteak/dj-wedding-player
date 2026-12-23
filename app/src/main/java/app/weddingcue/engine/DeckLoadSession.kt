package app.weddingcue.engine

import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Native operations that a [DeckLoadSession] needs besides the load itself.
 */
internal interface DeckNativePort {
    fun unload(deck: Int)
    fun loaded(deck: Int): Boolean
}

/**
 * Serializes load and unload for one deck.
 *
 * At most one native load or unload runs at a time. Requests run in order.
 * If a newer request arrives while an older one is still queued, the queued
 * older request is skipped (latest wins). An in-flight request always finishes,
 * then the newest request runs.
 *
 * An [AutoCloseable] track stays open until the native engine no longer
 * references it: after the next successful load, or after an unload. A failed
 * load follows [dj_load]: analysis can fail before the deck is touched, so the
 * previous track may still be loaded; a later failure unloads the deck.
 */
internal class DeckLoadSession(
    private val deck: Int,
    private val port: DeckNativePort,
    private val executor: Executor,
    private val postToMain: (Runnable) -> Unit,
) {
    private val generation = AtomicInteger(0)
    private val pending = AtomicInteger(0)
    private val heldLock = Any()
    private var held: AutoCloseable? = null

    fun currentGeneration(): Int = generation.get()

    fun isIdle(): Boolean = pending.get() == 0

    fun heldTrack(): AutoCloseable? = synchronized(heldLock) { held }

    /**
     * Queue a load. [openAndLoad] runs on the serial thread and must return the
     * opened track after the engine has accepted it, or throw. On throw the
     * opener must already have closed any track it opened for this attempt.
     */
    fun requestLoad(
        openAndLoad: () -> AutoCloseable,
        onSuccess: () -> Unit,
        onFailure: (engineLoaded: Boolean) -> Unit,
    ): Int {
        val gen = generation.incrementAndGet()
        pending.incrementAndGet()
        executor.execute {
            try {
                if (gen != generation.get()) return@execute
                val result = runCatching { openAndLoad() }
                result.fold(
                    onSuccess = { track ->
                        replaceHeld(track)
                        postIfCurrent(gen, onSuccess)
                    },
                    onFailure = {
                        val engineLoaded = port.loaded(deck)
                        if (!engineLoaded) {
                            closeHeld()
                        }
                        postIfCurrent(gen) { onFailure(engineLoaded) }
                    },
                )
            } finally {
                pending.decrementAndGet()
            }
        }
        return gen
    }

    fun requestUnload(onUnloaded: () -> Unit = {}): Int {
        val gen = generation.incrementAndGet()
        pending.incrementAndGet()
        executor.execute {
            try {
                if (gen != generation.get()) return@execute
                port.unload(deck)
                closeHeld()
                postIfCurrent(gen, onUnloaded)
            } finally {
                pending.decrementAndGet()
            }
        }
        return gen
    }

    private fun postIfCurrent(gen: Int, block: () -> Unit) {
        postToMain {
            if (gen == generation.get()) block()
        }
    }

    private fun replaceHeld(track: AutoCloseable) {
        val previous = synchronized(heldLock) {
            val old = held
            held = track
            old
        }
        previous?.close()
    }

    private fun closeHeld() {
        val previous = synchronized(heldLock) {
            val old = held
            held = null
            old
        }
        previous?.close()
    }
}

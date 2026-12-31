package app.weddingcue.drive

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Copies a Drive media stream into the cache file.
 *
 * The reader never waits on the UI. Progress is reported for every filled
 * buffer; the caller decides how often to publish that to the screen.
 * A stop, a short stream, or an IO failure deletes [file] unless
 * [deleteOnStop] says to keep it (pause keeps the partial so a later resume
 * can send a Range header). A stopped or failed copy never returns success,
 * so the caller must not insert the track.
 */
internal object DriveByteCopy {
    const val BUFFER_BYTES = 256 * 1024
    const val PROGRESS_INTERVAL_MS = 200L

    class Stopped(val reason: String) : RuntimeException(reason)

    fun copyToFile(
        input: InputStream,
        file: File,
        append: Boolean,
        already: Long,
        expectedTotal: Long,
        maxBytes: Long,
        stopReason: () -> String?,
        deleteOnStop: (String) -> Boolean = { true },
        onProgress: (Long) -> Unit = {},
    ): Long {
        file.parentFile?.mkdirs()
        try {
            FileOutputStream(file, append).use { output ->
                val copied = copy(input, output, already, maxBytes, stopReason, onProgress)
                if (expectedTotal > 0L && copied < expectedTotal) throw Stopped("short")
                return copied
            }
        } catch (stopped: Stopped) {
            if (deleteOnStop(stopped.reason)) file.delete()
            throw stopped
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
    }

    fun copy(
        input: InputStream,
        output: OutputStream,
        already: Long,
        maxBytes: Long,
        stopReason: () -> String?,
        onProgress: (Long) -> Unit,
    ): Long {
        val buffer = ByteArray(BUFFER_BYTES)
        var total = already
        while (true) {
            stopReason()?.let { throw Stopped(it) }
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0 && total > maxBytes - read) throw Stopped("cap")
            output.write(buffer, 0, read)
            total += read
            onProgress(total)
        }
        output.flush()
        return total
    }
}

/** Drops UI updates that arrive faster than [intervalMs]. The reader does not wait. */
internal class ProgressGate(private val intervalMs: Long) {
    private var lastMs = Long.MIN_VALUE

    fun allow(nowMs: Long, force: Boolean = false): Boolean {
        if (!force && lastMs != Long.MIN_VALUE && nowMs - lastMs < intervalMs) return false
        lastMs = nowMs
        return true
    }
}

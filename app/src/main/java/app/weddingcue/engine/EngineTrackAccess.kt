package app.weddingcue.engine

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

/**
 * Opens a track for [DjEngine.load], which needs a filesystem path.
 *
 * The WeddingCue decoder uses `fopen` / `::open` on that path, including later
 * reopens while the deck stays loaded. `/proc/self/fd/<fd>` works for those
 * calls as long as the [ParcelFileDescriptor] stays open. If a load through
 * that path fails, the file is copied into the app cache and the copy is
 * deleted on [OpenedTrack.close].
 */
class EngineTrackAccess(private val context: Context) {
    data class OpenedTrack(
        val path: String,
        val displayName: String,
        val usedFdPath: Boolean,
        private val pfd: ParcelFileDescriptor?,
        private val cacheFile: File?,
    ) : AutoCloseable {
        override fun close() {
            runCatching { pfd?.close() }
            cacheFile?.delete()
        }
    }

    fun open(uri: Uri): OpenedTrack {
        val name = displayName(uri)
        if (uri.scheme == "file") {
            val path = uri.path ?: error("file URI has no path")
            return OpenedTrack(path, name, usedFdPath = false, pfd = null, cacheFile = null)
        }
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: error("Could not open $uri")
        return OpenedTrack(
            path = "/proc/self/fd/${pfd.fd}",
            displayName = name,
            usedFdPath = true,
            pfd = pfd,
            cacheFile = null,
        )
    }

    fun copyToCache(uri: Uri): OpenedTrack {
        val name = displayName(uri)
        val dir = File(context.cacheDir, "engine-lab").apply { mkdirs() }
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "track" }
        val dest = File(dir, "${System.nanoTime()}-$safe")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: error("Could not copy $uri")
        return OpenedTrack(
            path = dest.absolutePath,
            displayName = name,
            usedFdPath = false,
            pfd = null,
            cacheFile = dest,
        )
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return uri.lastPathSegment ?: "track"
        }
        val cursor = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        }.getOrNull()
        cursor?.use {
            if (it.moveToFirst()) {
                val value = it.getString(0)
                if (!value.isNullOrBlank()) return value
            }
        }
        return uri.lastPathSegment ?: "track"
    }
}

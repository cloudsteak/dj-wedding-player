package app.weddingcue.security

import java.io.File

object StorageGuard {
    fun childFile(directory: File, name: String): File? {
        if (name.isBlank() || name.any { it == '/' || it == '\\' || it == '\u0000' }) return null
        val root = directory.canonicalFile
        val file = File(root, name).canonicalFile
        if (file.parentFile != root) return null
        return file
    }

    fun isDirectChild(directory: File, candidate: File): Boolean {
        val root = directory.canonicalFile
        val file = runCatching { candidate.canonicalFile }.getOrNull() ?: return false
        return file.parentFile == root && file.isFile
    }
}

package app.weddingcue.ui

fun namedArtist(value: String): String? {
    val artist = value.trim()
    if (artist.isEmpty() || artist.equals("<unknown>", ignoreCase = true)) return null
    return artist
}

fun formatClock(ms: Long): String {
    val safe = ms.coerceAtLeast(0L) / 1000L
    val seconds = safe % 60
    val minutes = (safe / 60) % 60
    val hours = safe / 3600
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}

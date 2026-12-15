package app.weddingcue.engine

/**
 * Where the last song was loaded from. Both deck folder buttons open this place.
 */
sealed class LoadPlace {
    data class Playlist(val playlistId: String, val entryId: String) : LoadPlace()
    data class Queue(val entryId: String) : LoadPlace()
    data class Library(
        val trackId: String,
        val area: LibraryArea,
        val folderId: String?,
        val folderName: String?,
    ) : LoadPlace()
}

enum class LibraryArea {
    TABLET,
    DRIVE,
    DOWNLOADED,
}

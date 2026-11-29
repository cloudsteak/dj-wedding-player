package app.weddingcue.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.util.UUID

class PlaylistRepository(
    private val db: AppDatabase,
    private val library: LibraryRepository,
) {
    fun summaries(): Flow<List<PlaylistSummary>> = db.playlists().observeSummaries()

    fun entries(playlistId: String): Flow<List<ResolvedEntry>> = flow {
        db.playlists().observeEntries(playlistId).collect { rows ->
            emit(rows.map { resolvePlaylist(it) })
        }
    }

    fun queue(): Flow<List<ResolvedEntry>> = flow {
        db.queue().observe().collect { rows ->
            emit(rows.map { resolveQueue(it) })
        }
    }

    suspend fun create(name: String): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        db.playlists().insert(PlaylistEntity(id, name.trim().ifBlank { "Lista" }, System.currentTimeMillis()))
        id
    }

    suspend fun rename(id: String, name: String) = withContext(Dispatchers.IO) {
        db.playlists().rename(id, name.trim())
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        db.playlists().deleteEntries(id)
        db.playlists().delete(id)
    }

    suspend fun addTrack(playlistId: String, track: TrackEntity) = withContext(Dispatchers.IO) {
        val position = db.playlists().maxPosition(playlistId) + 1
        db.playlists().insertEntry(entryFrom(playlistId, position, track))
    }

    suspend fun removeEntry(entryId: String) = withContext(Dispatchers.IO) {
        db.playlists().deleteEntry(entryId)
    }

    suspend fun moveEntry(playlistId: String, from: Int, to: Int) = withContext(Dispatchers.IO) {
        val items = db.playlists().entries(playlistId).toMutableList()
        if (from !in items.indices || to !in items.indices || from == to) return@withContext
        val moved = items.removeAt(from)
        items.add(to, moved)
        items.forEachIndexed { index, entry ->
            db.playlists().updatePosition(entry.entryId, index)
        }
    }

    suspend fun addToQueue(track: TrackEntity) = withContext(Dispatchers.IO) {
        val position = db.queue().maxPosition() + 1
        db.queue().insert(queueFrom(position, track))
    }

    suspend fun addPlaylistToQueue(playlistId: String) = withContext(Dispatchers.IO) {
        var position = db.queue().maxPosition() + 1
        for (entry in db.playlists().entries(playlistId)) {
            val track = db.tracks().get(entry.trackId)
            db.queue().insert(
                QueueEntryEntity(
                    entryId = UUID.randomUUID().toString(),
                    position = position,
                    trackId = entry.trackId,
                    title = entry.title,
                    artist = entry.artist,
                    fileName = entry.fileName,
                    durationMs = entry.durationMs,
                    playUri = track?.playUri ?: entry.playUri,
                    source = entry.source,
                ),
            )
            position += 1
        }
    }

    suspend fun removeQueue(entryId: String) = withContext(Dispatchers.IO) {
        db.queue().delete(entryId)
    }

    suspend fun clearQueue() = withContext(Dispatchers.IO) {
        db.queue().clear()
    }

    suspend fun moveQueue(from: Int, to: Int) = withContext(Dispatchers.IO) {
        val items = db.queue().entries().toMutableList()
        if (from !in items.indices || to !in items.indices || from == to) return@withContext
        val moved = items.removeAt(from)
        items.add(to, moved)
        items.forEachIndexed { index, entry ->
            db.queue().updatePosition(entry.entryId, index)
        }
    }

    suspend fun playlistName(id: String): String? = db.playlists().get(id)?.name

    suspend fun resolvedPlaylist(id: String): List<ResolvedEntry> =
        db.playlists().entries(id).map { resolvePlaylist(it) }

    suspend fun resolvedQueue(): List<ResolvedEntry> =
        db.queue().entries().map { resolveQueue(it) }

    private suspend fun resolvePlaylist(entry: PlaylistEntryEntity): ResolvedEntry {
        val uri = library.resolve(entry.trackId, entry.playUri)
        return ResolvedEntry(
            entryId = entry.entryId,
            trackId = entry.trackId,
            title = entry.title,
            artist = entry.artist,
            durationMs = entry.durationMs,
            playUri = uri ?: entry.playUri,
            available = uri != null,
        )
    }

    private suspend fun resolveQueue(entry: QueueEntryEntity): ResolvedEntry {
        val uri = library.resolve(entry.trackId, entry.playUri)
        return ResolvedEntry(
            entryId = entry.entryId,
            trackId = entry.trackId,
            title = entry.title,
            artist = entry.artist,
            durationMs = entry.durationMs,
            playUri = uri ?: entry.playUri,
            available = uri != null,
        )
    }

    private fun entryFrom(playlistId: String, position: Int, track: TrackEntity) = PlaylistEntryEntity(
        entryId = UUID.randomUUID().toString(),
        playlistId = playlistId,
        position = position,
        trackId = track.id,
        title = track.title,
        artist = track.artist,
        fileName = track.fileName,
        durationMs = track.durationMs,
        playUri = track.playUri,
        source = track.source,
    )

    private fun queueFrom(position: Int, track: TrackEntity) = QueueEntryEntity(
        entryId = UUID.randomUUID().toString(),
        position = position,
        trackId = track.id,
        title = track.title,
        artist = track.artist,
        fileName = track.fileName,
        durationMs = track.durationMs,
        playUri = track.playUri,
        source = track.source,
    )
}

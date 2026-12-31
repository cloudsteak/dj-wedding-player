package app.weddingcue.data

import app.weddingcue.model.PlaylistSort
import app.weddingcue.model.keySortIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.util.UUID

class PlaylistRepository(
    private val db: AppDatabase,
    private val library: LibraryRepository,
) {
    var onChanged: (() -> Unit)? = null

    fun summaries(): Flow<List<PlaylistSummary>> = db.playlists().observeSummaries()

    fun entries(playlistId: String): Flow<List<ResolvedEntry>> = flow {
        combine(db.playlists().observeEntries(playlistId), db.tracks().observeFacts()) { rows, facts ->
            rows to facts
        }.collect { (rows, facts) ->
            val byId = facts.associateBy { it.id }
            val resolved = ArrayList<ResolvedEntry>(rows.size)
            for (row in rows) resolved.add(resolvePlaylist(row, byId[row.trackId]))
            emit(resolved)
        }
    }

    fun queue(): Flow<List<ResolvedEntry>> = flow {
        combine(db.queue().observe(), db.tracks().observeFacts()) { rows, facts ->
            rows to facts
        }.collect { (rows, facts) ->
            val byId = facts.associateBy { it.id }
            val resolved = ArrayList<ResolvedEntry>(rows.size)
            for (row in rows) resolved.add(resolveQueue(row, byId[row.trackId]))
            emit(resolved)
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
        onChanged?.invoke()
    }

    suspend fun containsTrack(playlistId: String, trackId: String): Boolean = withContext(Dispatchers.IO) {
        db.playlists().trackIds(playlistId).contains(trackId)
    }

    suspend fun trackIds(playlistId: String): List<String> = withContext(Dispatchers.IO) {
        db.playlists().trackIds(playlistId).distinct()
    }

    suspend fun addTrack(playlistId: String, track: TrackEntity) = withContext(Dispatchers.IO) {
        val next = maxOf(
            db.playlists().maxPosition(playlistId),
            db.playlists().maxAddedOrder(playlistId),
        ) + 1
        db.playlists().insertEntry(entryFrom(playlistId, next, next, next, track))
        onChanged?.invoke()
    }

    suspend fun removeEntry(entryId: String) = withContext(Dispatchers.IO) {
        db.playlists().deleteEntry(entryId)
        onChanged?.invoke()
    }

    suspend fun moveEntry(
        playlistId: String,
        from: Int,
        to: Int,
        editDefault: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        val items = db.playlists().entries(playlistId).toMutableList()
        if (from !in items.indices || to !in items.indices || from == to) return@withContext
        val moved = items.removeAt(from)
        items.add(to, moved)
        items.forEachIndexed { index, entry ->
            db.playlists().updatePosition(entry.entryId, index)
            // Drag in default mode updates the remembered default view.
            if (editDefault) db.playlists().updateDefaultOrder(entry.entryId, index)
        }
        onChanged?.invoke()
    }

    suspend fun sortPlaylist(playlistId: String, sort: PlaylistSort) = withContext(Dispatchers.IO) {
        val resolved = resolvedPlaylist(playlistId)
        if (resolved.isEmpty()) return@withContext
        val byId = db.playlists().entries(playlistId).associateBy { it.entryId }
        val ordered = when (sort) {
            PlaylistSort.DEFAULT ->
                resolved.sortedBy { byId[it.entryId]?.defaultOrder ?: Int.MAX_VALUE }
            PlaylistSort.DATE_ADDED ->
                resolved.sortedBy { byId[it.entryId]?.addedOrder ?: Int.MAX_VALUE }
            PlaylistSort.BPM -> resolved.sortedWith(
                compareBy<ResolvedEntry, Float?>(nullsLast()) { it.bpm }.thenBy { it.title },
            )
            PlaylistSort.KEY -> resolved.sortedWith(
                compareBy<ResolvedEntry> { keySortIndex(it.musicalKey) }.thenBy { it.title },
            )
            PlaylistSort.DURATION -> resolved.sortedWith(
                compareBy<ResolvedEntry> { it.durationMs }.thenBy { it.title },
            )
        }
        ordered.forEachIndexed { index, entry ->
            db.playlists().updatePosition(entry.entryId, index)
        }
        onChanged?.invoke()
    }

    suspend fun shufflePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        val items = db.playlists().entries(playlistId).shuffled()
        items.forEachIndexed { index, entry ->
            db.playlists().updatePosition(entry.entryId, index)
        }
        onChanged?.invoke()
    }

    /** Restore play order to the default (drag-editable) view. */
    suspend fun resetPlaylistOrder(playlistId: String) = withContext(Dispatchers.IO) {
        sortPlaylist(playlistId, PlaylistSort.DEFAULT)
    }

    suspend fun addToQueue(track: TrackEntity) = withContext(Dispatchers.IO) {
        val position = db.queue().maxPosition() + 1
        db.queue().insert(queueFrom(position, track))
        onChanged?.invoke()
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
        onChanged?.invoke()
    }

    suspend fun removeQueue(entryId: String) = withContext(Dispatchers.IO) {
        db.queue().delete(entryId)
        onChanged?.invoke()
    }

    suspend fun clearQueue() = withContext(Dispatchers.IO) {
        db.queue().clear()
        onChanged?.invoke()
    }

    suspend fun moveQueue(from: Int, to: Int) = withContext(Dispatchers.IO) {
        val items = db.queue().entries().toMutableList()
        if (from !in items.indices || to !in items.indices || from == to) return@withContext
        val moved = items.removeAt(from)
        items.add(to, moved)
        items.forEachIndexed { index, entry ->
            db.queue().updatePosition(entry.entryId, index)
        }
        onChanged?.invoke()
    }

    suspend fun playlistName(id: String): String? = db.playlists().get(id)?.name

    suspend fun resolvedPlaylist(id: String): List<ResolvedEntry> {
        val byId = db.tracks().facts().associateBy { it.id }
        val rows = db.playlists().entries(id)
        val resolved = ArrayList<ResolvedEntry>(rows.size)
        for (row in rows) resolved.add(resolvePlaylist(row, byId[row.trackId]))
        return resolved
    }

    suspend fun resolvedQueue(): List<ResolvedEntry> {
        val byId = db.tracks().facts().associateBy { it.id }
        val rows = db.queue().entries()
        val resolved = ArrayList<ResolvedEntry>(rows.size)
        for (row in rows) resolved.add(resolveQueue(row, byId[row.trackId]))
        return resolved
    }

    private suspend fun resolvePlaylist(entry: PlaylistEntryEntity, facts: TrackFacts?): ResolvedEntry {
        val uri = library.resolve(entry.trackId, entry.playUri)
        return ResolvedEntry(
            entryId = entry.entryId,
            trackId = entry.trackId,
            title = entry.title,
            artist = entry.artist,
            durationMs = entry.durationMs,
            playUri = uri ?: entry.playUri,
            available = uri != null,
            bpm = facts?.bpm,
            musicalKey = facts?.musicalKey?.takeIf { it.isNotBlank() },
            fileStatus = facts?.fileStatus ?: TrackFileStatus.PENDING,
        )
    }

    private suspend fun resolveQueue(entry: QueueEntryEntity, facts: TrackFacts?): ResolvedEntry {
        val uri = library.resolve(entry.trackId, entry.playUri)
        return ResolvedEntry(
            entryId = entry.entryId,
            trackId = entry.trackId,
            title = entry.title,
            artist = entry.artist,
            durationMs = entry.durationMs,
            playUri = uri ?: entry.playUri,
            available = uri != null,
            bpm = facts?.bpm,
            musicalKey = facts?.musicalKey?.takeIf { it.isNotBlank() },
            fileStatus = facts?.fileStatus ?: TrackFileStatus.PENDING,
        )
    }

    private fun entryFrom(
        playlistId: String,
        position: Int,
        addedOrder: Int,
        defaultOrder: Int,
        track: TrackEntity,
    ) = PlaylistEntryEntity(
        entryId = UUID.randomUUID().toString(),
        playlistId = playlistId,
        position = position,
        addedOrder = addedOrder,
        defaultOrder = defaultOrder,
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

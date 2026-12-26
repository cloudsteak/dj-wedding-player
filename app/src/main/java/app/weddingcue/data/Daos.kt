package app.weddingcue.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY name")
    fun observe(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    suspend fun all(): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE treeUri = :treeUri")
    suspend fun delete(treeUri: String)
}

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE folderUri = :folder ORDER BY title COLLATE NOCASE")
    fun observeFolder(folder: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE downloaded = 1 ORDER BY title COLLATE NOCASE")
    fun observeDownloaded(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE downloaded = 1")
    suspend fun downloaded(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun get(id: String): TrackEntity?

    @Query("SELECT * FROM tracks ORDER BY fileName")
    suspend fun all(): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(track: TrackEntity)

    @Query("SELECT id FROM tracks WHERE folderUri = :folder")
    suspend fun idsInFolder(folder: String): List<String>

    @Query("DELETE FROM tracks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM tracks WHERE folderUri = :folder")
    suspend fun deleteFolder(folder: String)

    @Query("SELECT * FROM tracks WHERE bpm IS NOT NULL OR firstBeatMs IS NOT NULL OR rms IS NOT NULL OR peak IS NOT NULL")
    suspend fun analyzed(): List<TrackEntity>

    @Query("SELECT id FROM tracks WHERE readable = 1 AND playUri IS NOT NULL")
    suspend fun readableIds(): List<String>

    @Query("SELECT id, bpm, musicalKey, tempoStable, fileStatus FROM tracks")
    fun observeFacts(): Flow<List<TrackFacts>>

    @Query("SELECT id, bpm, musicalKey, tempoStable, fileStatus FROM tracks")
    suspend fun facts(): List<TrackFacts>

    @Query("SELECT * FROM tracks WHERE musicalKey IS NULL AND readable = 1")
    suspend fun missingKey(): List<TrackEntity>

    @Query(
        """
        UPDATE tracks
        SET bpm = :bpm, firstBeatMs = :firstBeatMs, rms = :rms, peak = :peak, musicalKey = :musicalKey,
            analysisState = :state, readable = :readable,
            downbeatBeatIndex = :downbeatBeatIndex,
            downbeatConfident = :downbeatConfident,
            tempoStable = :tempoStable,
            gridLocked = :gridLocked,
            fileStatus = :fileStatus,
            fileStatusReason = :fileStatusReason,
            checkedSizeBytes = :checkedSizeBytes,
            checkedModifiedMs = :checkedModifiedMs,
            durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END
        WHERE id = :id
        """,
    )
    suspend fun updateAnalysis(
        id: String,
        bpm: Float?,
        firstBeatMs: Long?,
        rms: Float?,
        peak: Float?,
        state: String,
        readable: Boolean,
        durationMs: Long,
        musicalKey: String?,
        downbeatBeatIndex: Int,
        downbeatConfident: Boolean,
        tempoStable: Boolean,
        gridLocked: Boolean,
        fileStatus: String,
        fileStatusReason: String?,
        checkedSizeBytes: Long,
        checkedModifiedMs: Long,
    )

    @Query(
        """
        UPDATE tracks
        SET fileStatus = :fileStatus, fileStatusReason = :fileStatusReason,
            checkedSizeBytes = :checkedSizeBytes, checkedModifiedMs = :checkedModifiedMs,
            analysisState = :analysisState, readable = :readable
        WHERE id = :id
        """,
    )
    suspend fun updateFileStatus(
        id: String,
        fileStatus: String,
        fileStatusReason: String?,
        checkedSizeBytes: Long,
        checkedModifiedMs: Long,
        analysisState: String,
        readable: Boolean,
    )

    @Query("UPDATE tracks SET peak = :peak WHERE id = :id")
    suspend fun updatePeak(id: String, peak: Float)

    @Query("UPDATE tracks SET gridLocked = 0 WHERE id = :id")
    suspend fun unlockGrid(id: String)

    @Query(
        """
        UPDATE tracks
        SET bpm = :bpm, firstBeatMs = :firstBeatMs, downbeatBeatIndex = :downbeatBeatIndex,
            downbeatConfident = :downbeatConfident, tempoStable = :tempoStable, gridLocked = 1
        WHERE id = :id
        """,
    )
    suspend fun updateGrid(
        id: String,
        bpm: Float,
        firstBeatMs: Long,
        downbeatBeatIndex: Int,
        downbeatConfident: Boolean,
        tempoStable: Boolean,
    )

    @Query("UPDATE tracks SET downloaded = :downloaded, playUri = :playUri, readable = :readable, sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateDownload(
        id: String,
        downloaded: Boolean,
        playUri: String?,
        readable: Boolean,
        sizeBytes: Long,
    )
}

@Dao
interface CueDao {
    @Query("SELECT * FROM cues WHERE trackId = :trackId ORDER BY slot")
    suspend fun forTrack(trackId: String): List<CueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(cue: CueEntity)

    @Query("DELETE FROM cues WHERE trackId = :trackId AND slot = :slot")
    suspend fun delete(trackId: String, slot: Int)

    @Query("DELETE FROM cues WHERE trackId = :trackId")
    suspend fun deleteTrack(trackId: String)

    @Query("SELECT * FROM cues")
    suspend fun all(): List<CueEntity>

    @Query("DELETE FROM cues")
    suspend fun deleteAll()
}

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id AS id, p.name AS name,
               COUNT(e.entryId) AS count,
               COALESCE(SUM(e.durationMs), 0) AS totalMs
        FROM playlists p
        LEFT JOIN playlist_entries e ON e.playlistId = p.id
        GROUP BY p.id
        ORDER BY p.createdAt
        """,
    )
    fun observeSummaries(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun get(id: String): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(playlist: PlaylistEntity)

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position")
    fun observeEntries(playlistId: String): Flow<List<PlaylistEntryEntity>>

    @Query("SELECT * FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position")
    suspend fun entries(playlistId: String): List<PlaylistEntryEntity>

    @Query("SELECT * FROM playlist_entries WHERE trackId = :trackId")
    suspend fun entriesForTrack(trackId: String): List<PlaylistEntryEntity>

    @Query("SELECT trackId FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun trackIds(playlistId: String): List<String>

    @Query("UPDATE playlist_entries SET trackId = :trackId, playUri = :playUri WHERE entryId = :entryId")
    suspend fun retargetEntry(entryId: String, trackId: String, playUri: String?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: PlaylistEntryEntity)

    @Query("DELETE FROM playlist_entries WHERE entryId = :entryId")
    suspend fun deleteEntry(entryId: String)

    @Query("DELETE FROM playlist_entries WHERE trackId = :trackId")
    suspend fun deleteEntriesForTrack(trackId: String)

    @Query("SELECT DISTINCT playlistId FROM playlist_entries WHERE trackId = :trackId")
    suspend fun playlistIdsWithTrack(trackId: String): List<String>

    @Query("DELETE FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun deleteEntries(playlistId: String)

    @Query("UPDATE playlist_entries SET position = :position WHERE entryId = :entryId")
    suspend fun updatePosition(entryId: String, position: Int)

    @Query("UPDATE playlist_entries SET defaultOrder = :defaultOrder WHERE entryId = :entryId")
    suspend fun updateDefaultOrder(entryId: String, defaultOrder: Int)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: String): Int

    @Query("SELECT COALESCE(MAX(addedOrder), -1) FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun maxAddedOrder(playlistId: String): Int

    @Query("SELECT * FROM playlists")
    suspend fun all(): List<PlaylistEntity>

    @Query("DELETE FROM playlists")
    suspend fun deleteAll()

    @Query("DELETE FROM playlist_entries")
    suspend fun deleteAllEntries()
}

@Dao
interface QueueDao {
    @Query("SELECT * FROM queue_entries ORDER BY position")
    fun observe(): Flow<List<QueueEntryEntity>>

    @Query("SELECT * FROM queue_entries ORDER BY position")
    suspend fun entries(): List<QueueEntryEntity>

    @Query("SELECT * FROM queue_entries WHERE trackId = :trackId")
    suspend fun entriesForTrack(trackId: String): List<QueueEntryEntity>

    @Query("UPDATE queue_entries SET trackId = :trackId, playUri = :playUri WHERE entryId = :entryId")
    suspend fun retarget(entryId: String, trackId: String, playUri: String?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: QueueEntryEntity)

    @Query("DELETE FROM queue_entries WHERE entryId = :entryId")
    suspend fun delete(entryId: String)

    @Query("DELETE FROM queue_entries WHERE trackId = :trackId")
    suspend fun deleteForTrack(trackId: String)

    @Query("DELETE FROM queue_entries")
    suspend fun clear()

    @Query("UPDATE queue_entries SET position = :position WHERE entryId = :entryId")
    suspend fun updatePosition(entryId: String, position: Int)

    @Query("SELECT COALESCE(MAX(position), -1) FROM queue_entries")
    suspend fun maxPosition(): Int
}

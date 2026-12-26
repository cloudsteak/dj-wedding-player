package app.weddingcue.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val treeUri: String,
    val name: String,
)

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val fileName: String,
    val durationMs: Long,
    val source: String,
    val playUri: String?,
    val folderUri: String?,
    val driveFileId: String?,
    val downloaded: Boolean,
    val readable: Boolean,
    val sizeBytes: Long,
    val bpm: Float?,
    val firstBeatMs: Long?,
    val rms: Float?,
    val analysisState: String,
    val peak: Float? = null,
    val musicalKey: String? = null,
    val downbeatBeatIndex: Int = 0,
    val downbeatConfident: Boolean = true,
    val tempoStable: Boolean = true,
    val gridLocked: Boolean = false,
    @ColumnInfo(defaultValue = "pending")
    val fileStatus: String = TrackFileStatus.PENDING,
    val fileStatusReason: String? = null,
    @ColumnInfo(defaultValue = "0")
    val modifiedMs: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val checkedSizeBytes: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val checkedModifiedMs: Long = 0L,
)

@Entity(
    tableName = "cues",
    primaryKeys = ["trackId", "slot"],
)
data class CueEntity(
    val trackId: String,
    val slot: Int,
    val positionMs: Long,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
)

@Entity(
    tableName = "playlist_entries",
    indices = [Index("playlistId")],
)
data class PlaylistEntryEntity(
    @PrimaryKey val entryId: String,
    val playlistId: String,
    /** Current play / list order (any active sort). */
    val position: Int,
    /** Original addition time. Never changed by drag or sorts. */
    val addedOrder: Int = 0,
    /**
     * Default view order. Starts as [addedOrder]; drag in default mode updates it.
     * Reset and "Default" restore [position] from this.
     */
    val defaultOrder: Int = 0,
    val trackId: String,
    val title: String,
    val artist: String,
    val fileName: String,
    val durationMs: Long,
    val playUri: String?,
    val source: String,
)

@Entity(tableName = "queue_entries")
data class QueueEntryEntity(
    @PrimaryKey val entryId: String,
    val position: Int,
    val trackId: String,
    val title: String,
    val artist: String,
    val fileName: String,
    val durationMs: Long,
    val playUri: String?,
    val source: String,
)

data class PlaylistSummary(
    val id: String,
    val name: String,
    val count: Int,
    val totalMs: Long,
)

data class ResolvedEntry(
    val entryId: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val playUri: String?,
    val available: Boolean,
    val bpm: Float? = null,
    val musicalKey: String? = null,
    val fileStatus: String = TrackFileStatus.PENDING,
)

data class TrackFacts(
    val id: String,
    val bpm: Float?,
    val musicalKey: String?,
    val tempoStable: Boolean,
    val fileStatus: String = TrackFileStatus.PENDING,
)

package app.weddingcue.data

import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import app.weddingcue.engine.TrackAnalyzer
import app.weddingcue.security.DriveSecurity
import app.weddingcue.security.StorageGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
class LibraryRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val analyzer: TrackAnalyzer,
) {
    val scanning = MutableStateFlow(false)

    fun folders(): Flow<List<FolderEntity>> = db.folders().observe()

    fun tracksIn(folderUri: String): Flow<List<TrackEntity>> = db.tracks().observeFolder(folderUri)

    fun downloaded(): Flow<List<TrackEntity>> = db.tracks().observeDownloaded()

    suspend fun addFolder(uri: Uri) {
        val name = DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "Folder"
        db.folders().insert(FolderEntity(uri.toString(), name))
        scanFolder(uri.toString())
    }

    suspend fun removeFolder(treeUri: String) {
        db.tracks().deleteFolder(treeUri)
        db.folders().delete(treeUri)
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(treeUri),
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    suspend fun rescanAll() {
        for (folder in db.folders().all()) {
            scanFolder(folder.treeUri)
        }
    }

    suspend fun scanFolder(treeUri: String) = withContext(Dispatchers.IO) {
        scanning.value = true
        try {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: return@withContext
            val found = ArrayList<TrackEntity>()
            walk(root, treeUri, found, 0)
            val keep = found.map { it.id }
            for (track in found) {
                val existing = db.tracks().get(track.id)
                db.tracks().upsert(
                    track.copy(
                        bpm = existing?.bpm,
                        firstBeatMs = existing?.firstBeatMs,
                        rms = existing?.rms,
                        analysisState = existing?.analysisState ?: "none",
                    ),
                )
                if (existing?.analysisState != "ready" && track.readable) {
                    analyzer.enqueue(track.id)
                }
            }
            val keepSet = keep.toHashSet()
            for (id in db.tracks().idsInFolder(treeUri)) {
                if (id !in keepSet) db.tracks().delete(id)
            }
        } finally {
            scanning.value = false
        }
    }

    suspend fun ensureDriveTrack(
        fileId: String,
        name: String,
        sizeBytes: Long,
        playUri: String?,
        downloaded: Boolean,
    ): TrackEntity {
        val id = driveId(fileId)
        val existing = db.tracks().get(id)
        val title = name.substringBeforeLast('.').ifBlank { name }
        val track = TrackEntity(
            id = id,
            title = existing?.title?.takeIf { it.isNotBlank() && downloaded } ?: title,
            artist = existing?.artist.orEmpty(),
            fileName = name,
            durationMs = existing?.durationMs ?: 0L,
            source = "drive",
            playUri = playUri ?: existing?.playUri,
            folderUri = null,
            driveFileId = fileId,
            downloaded = downloaded,
            readable = existing?.readable ?: downloaded,
            sizeBytes = sizeBytes,
            bpm = existing?.bpm,
            firstBeatMs = existing?.firstBeatMs,
            rms = existing?.rms,
            analysisState = existing?.analysisState ?: "none",
        )
        db.tracks().upsert(track)
        return track
    }

    suspend fun markDownloaded(track: TrackEntity) {
        db.tracks().upsert(track)
        if (track.readable && track.analysisState != "ready") {
            analyzer.enqueue(track.id)
        }
    }

    suspend fun deleteDownload(trackId: String) {
        val track = db.tracks().get(trackId) ?: return
        deletePlayFile(track.playUri)
        db.tracks().updateDownload(
            id = trackId,
            downloaded = false,
            playUri = null,
            readable = false,
            sizeBytes = track.sizeBytes,
        )
    }

    suspend fun clearCache() {
        for (track in db.tracks().downloaded()) {
            deletePlayFile(track.playUri)
            db.tracks().updateDownload(
                id = track.id,
                downloaded = false,
                playUri = null,
                readable = false,
                sizeBytes = track.sizeBytes,
            )
        }
        cacheDir().listFiles()?.forEach { it.delete() }
    }

    fun cacheBytes(): Long {
        val dir = cacheDir()
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun freeBytes(): Long = StatFs(context.filesDir.absolutePath).availableBytes

    fun cacheFile(fileId: String, name: String): File {
        val id = DriveSecurity.fileId(fileId) ?: error("drive")
        val ext = name.substringAfterLast('.', "mp3").lowercase().filter { it.isLetterOrDigit() }
        val safe = if (ext == "wav" || ext == "mp3") ext else "mp3"
        return StorageGuard.childFile(cacheDir(), "$id.$safe") ?: error("drive")
    }

    suspend fun track(id: String): TrackEntity? = db.tracks().get(id)

    fun requestAnalysis(trackId: String) {
        analyzer.enqueue(trackId)
    }

    suspend fun cues(trackId: String): List<CueEntity> = db.cues().forTrack(trackId)

    suspend fun putCue(trackId: String, slot: Int, positionMs: Long) {
        db.cues().upsert(CueEntity(trackId, slot, positionMs))
    }

    suspend fun clearCue(trackId: String, slot: Int) {
        db.cues().delete(trackId, slot)
    }

    suspend fun resolve(trackId: String, fallbackUri: String?): String? {
        val track = db.tracks().get(trackId)
        if (track?.readable == false && track.playUri == null && fallbackUri == null) return null
        val uri = track?.playUri ?: fallbackUri
        if (uri.isNullOrBlank()) return null
        if (track?.readable == false) return null
        return if (uriExists(uri)) uri else null
    }

    fun uriExists(value: String): Boolean {
        return try {
            val uri = Uri.parse(value)
            when (uri.scheme) {
                "file" -> {
                    val path = uri.path ?: return false
                    val file = File(path)
                    StorageGuard.isDirectChild(cacheDir(), file) && file.length() > 0L
                }
                else -> context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun walk(dir: DocumentFile, folderUri: String, out: MutableList<TrackEntity>, depth: Int) {
        if (depth > 8 || out.size >= 5_000) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                walk(child, folderUri, out, depth + 1)
            } else if (isAudio(child.name, child.type)) {
                out += readTrack(child, folderUri)
            }
        }
    }

    private fun readTrack(file: DocumentFile, folderUri: String): TrackEntity {
        val name = file.name ?: "audio"
        val uri = file.uri
        val meta = readMeta(uri, name)
        return TrackEntity(
            id = tabletId(uri),
            title = meta.title,
            artist = meta.artist,
            fileName = name,
            durationMs = meta.durationMs,
            source = "tablet",
            playUri = uri.toString(),
            folderUri = folderUri,
            driveFileId = null,
            downloaded = false,
            readable = meta.readable,
            sizeBytes = file.length(),
            bpm = null,
            firstBeatMs = null,
            rms = null,
            analysisState = "none",
        )
    }

    private fun readMeta(uri: Uri, fileName: String): Meta {
        val fallbackTitle = fileName.substringBeforeLast('.').ifBlank { fileName }
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: fallbackTitle
            val artist = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            val duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            Meta(title, artist, duration, readable = true)
        } catch (_: Exception) {
            Meta(fallbackTitle, "", 0L, readable = false)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun deletePlayFile(playUri: String?) {
        if (playUri.isNullOrBlank()) return
        val uri = Uri.parse(playUri)
        if (uri.scheme == "file") {
            val path = uri.path ?: return
            val file = File(path)
            if (StorageGuard.isDirectChild(cacheDir(), file)) file.delete()
        }
    }

    private fun cacheDir(): File = File(context.filesDir, "drive-cache").apply { mkdirs() }

    private fun isAudio(name: String?, mime: String?): Boolean {
        val lowerName = name?.lowercase().orEmpty()
        val lowerMime = mime?.lowercase().orEmpty()
        if (lowerName.endsWith(".mp3") || lowerName.endsWith(".wav")) return true
        return lowerMime == "audio/mpeg" ||
            lowerMime == "audio/mp3" ||
            lowerMime == "audio/wav" ||
            lowerMime == "audio/x-wav" ||
            lowerMime == "audio/wave"
    }

    private data class Meta(
        val title: String,
        val artist: String,
        val durationMs: Long,
        val readable: Boolean,
    )

    companion object {
        fun tabletId(uri: Uri): String = "tablet:$uri"
        fun driveId(fileId: String): String = "drive:$fileId"
    }
}

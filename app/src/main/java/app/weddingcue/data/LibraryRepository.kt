package app.weddingcue.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import app.weddingcue.engine.BeatGrid
import app.weddingcue.engine.MixMath
import app.weddingcue.engine.TrackAnalyzer
import app.weddingcue.security.DriveSecurity
import app.weddingcue.security.StorageGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
class LibraryRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val analyzer: TrackAnalyzer,
) {
    val scanning = MutableStateFlow(false)
    val analyzing = analyzer.remaining
    var onListsChanged: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _gridUpdateNeeded = MutableStateFlow(false)
    private val _gridUpdateRunning = MutableStateFlow(false)

    /** The beat measurement changed and the library still has the previous grids. */
    val gridUpdateNeeded: StateFlow<Boolean> = _gridUpdateNeeded

    /** The full-library remeasure is in progress. */
    val gridUpdateRunning: StateFlow<Boolean> = _gridUpdateRunning

    private var gridUpdateArmed = false
    private var gridUpdateSawWork = false
    private var loudnessArmed = false
    private var loudnessSawWork = false
    private val libraryLock = Mutex()

    init {
        val stored = analysisPrefs().getInt(BEAT_GRID_VERSION, 0)
        if (stored in 1 until BeatGrid.VERSION) _gridUpdateNeeded.value = true
        scope.launch {
            analyzer.remaining.collect { count -> onAnalyzerRemaining(count) }
        }
        scope.launch(Dispatchers.IO) {
            libraryLock.withLock { collapseTabletDuplicates() }
            refreshLoudness()
            refreshFileCheck()
        }
    }

    fun folders(): Flow<List<FolderEntity>> = db.folders().observe()

    fun tracksIn(folderUri: String): Flow<List<TrackEntity>> = db.tracks().observeFolder(folderUri)

    fun downloaded(): Flow<List<TrackEntity>> = db.tracks().observeDownloaded()

    suspend fun addFolder(uri: Uri) {
        val name = DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "Folder"
        db.folders().insert(FolderEntity(uri.toString(), name))
        scanFolder(uri.toString())
    }

    suspend fun removeFolder(treeUri: String) {
        val ids = db.tracks().idsInFolder(treeUri)
        forgetTracks(ids)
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
            if (folder.treeUri == TABLET_LIBRARY) importTabletMusic(folder.name) else scanFolder(folder.treeUri)
        }
        enqueueMissingKeys()
        refreshGridUpdate()
    }

    /**
     * A newer beat measurement does not remeasure the library by itself.
     * The player keeps a warning up until [reanalyzeLibrary] finishes.
     */
    suspend fun refreshGridUpdate() {
        val measured = db.tracks().analyzed().count { it.readable && it.playUri != null }
        when (gridUpdateChoice(analysisPrefs().getInt(BEAT_GRID_VERSION, 0), BeatGrid.VERSION, measured)) {
            GridUpdateChoice.UpToDate -> _gridUpdateNeeded.value = false
            GridUpdateChoice.Stamp -> markGridCurrent()
            GridUpdateChoice.Ask -> _gridUpdateNeeded.value = true
        }
    }

    suspend fun enqueueMissingKeys() {
        for (track in db.tracks().missingKey()) {
            enqueueIfNeeded(track)
        }
    }

    private suspend fun refreshFileCheck() {
        val stored = analysisPrefs().getInt(FILE_CHECK_VERSION, 0)
        val pending = db.tracks().all().filter { needsAnalysis(it) }
        if (pending.isNotEmpty()) {
            analyzer.enqueueAll(pending.map { it.id })
        }
        if (stored < TrackFileStatus.VERSION) {
            analysisPrefs().edit().putInt(FILE_CHECK_VERSION, TrackFileStatus.VERSION).apply()
        }
    }

    private fun needsAnalysis(track: TrackEntity, forcePending: Boolean = false): Boolean {
        if (track.playUri.isNullOrBlank()) return false
        val status = TrackFileStatus.normalize(track.fileStatus)
        if (status == TrackFileStatus.DAMAGED) {
            return TrackFileStatus.fileChanged(
                track.sizeBytes,
                track.modifiedMs,
                track.checkedSizeBytes,
                track.checkedModifiedMs,
            )
        }
        if (forcePending) return true
        return TrackFileStatus.shouldAnalyze(
            status = track.fileStatus,
            sizeBytes = track.sizeBytes,
            modifiedMs = track.modifiedMs,
            checkedSizeBytes = track.checkedSizeBytes,
            checkedModifiedMs = track.checkedModifiedMs,
            analysisState = track.analysisState,
            musicalKey = track.musicalKey,
            peak = track.peak,
        )
    }

    private fun enqueueIfNeeded(track: TrackEntity, forcePending: Boolean = false) {
        if (needsAnalysis(track, forcePending)) analyzer.enqueue(track.id)
    }

    suspend fun importTabletMusic(folderName: String): Boolean = withContext(Dispatchers.IO) {
        scanning.value = true
        try {
            val found = queryDeviceAudio()
            db.folders().insert(FolderEntity(TABLET_LIBRARY, folderName))
            storeFound(TABLET_LIBRARY, found, dropMissingMedia = true)
            true
        } catch (_: SecurityException) {
            false
        } finally {
            scanning.value = false
        }
    }

    suspend fun addPickedFiles(folderName: String, uris: List<Uri>) = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext
        scanning.value = true
        try {
            db.folders().insert(FolderEntity(TABLET_LIBRARY, folderName))
            val found = uris.mapNotNull { uri ->
                val (name, size) = displayName(uri)
                if (!isAudio(name, context.contentResolver.getType(uri))) return@mapNotNull null
                val meta = readMeta(uri, name)
                contentTrack(uri, name, size, TABLET_LIBRARY, meta)
            }
            storeFound(TABLET_LIBRARY, found, dropMissingMedia = false)
        } finally {
            scanning.value = false
        }
    }

    suspend fun scanFolder(treeUri: String) = withContext(Dispatchers.IO) {
        scanning.value = true
        try {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: return@withContext
            val found = ArrayList<TrackEntity>()
            walk(root, treeUri, found, 0)
            storeFound(treeUri, found, dropMissingMedia = true)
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
            peak = existing?.peak,
            analysisState = existing?.analysisState ?: "none",
            musicalKey = existing?.musicalKey,
            fileStatus = existing?.fileStatus ?: TrackFileStatus.PENDING,
            fileStatusReason = existing?.fileStatusReason,
            modifiedMs = existing?.modifiedMs ?: 0L,
            checkedSizeBytes = existing?.checkedSizeBytes ?: 0L,
            checkedModifiedMs = existing?.checkedModifiedMs ?: 0L,
        )
        val stored = if (existing != null && existing.sizeBytes != sizeBytes && sizeBytes > 0L) {
            track.copy(fileStatus = TrackFileStatus.PENDING, fileStatusReason = null, sizeBytes = sizeBytes)
        } else {
            track
        }
        db.tracks().upsert(stored)
        return stored
    }

    suspend fun markDownloaded(track: TrackEntity) {
        db.tracks().upsert(track)
        enqueueIfNeeded(track)
    }

    suspend fun deleteDownload(trackId: String) {
        val track = db.tracks().get(trackId) ?: return
        deletePlayFile(track.playUri)
        WaveformStore.file(context, trackId).delete()
        db.tracks().updateDownload(
            id = trackId,
            downloaded = false,
            playUri = null,
            readable = false,
            sizeBytes = track.sizeBytes,
        )
        removeTrackFromLists(trackId)
    }

    suspend fun clearCache() {
        val downloaded = db.tracks().downloaded()
        for (track in downloaded) {
            deletePlayFile(track.playUri)
            WaveformStore.file(context, track.id).delete()
            db.tracks().updateDownload(
                id = track.id,
                downloaded = false,
                playUri = null,
                readable = false,
                sizeBytes = track.sizeBytes,
            )
        }
        cacheDir().listFiles()?.forEach { it.delete() }
        forgetListEntries(downloaded.map { it.id })
    }

    fun cacheBytes(): Long {
        val dir = cacheDir()
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun freeBytes(): Long = StatFs(context.filesDir.absolutePath).availableBytes

    fun cacheFile(fileId: String, name: String, mime: String? = null): File {
        val id = DriveSecurity.fileId(fileId) ?: error("drive")
        val safe = AudioFormats.cacheExtension(name, mime)
        return StorageGuard.childFile(cacheDir(), "$id.$safe") ?: error("drive")
    }

    suspend fun track(id: String): TrackEntity? = db.tracks().get(id)

    suspend fun storeNativePeak(id: String, peak: Float) {
        db.tracks().updatePeak(id, peak)
    }

    fun requestAnalysis(trackId: String) {
        scope.launch(Dispatchers.IO) {
            val track = db.tracks().get(trackId) ?: return@launch
            enqueueIfNeeded(track, forcePending = true)
        }
    }

    fun reanalyze(trackIds: Collection<String>) {
        scope.launch(Dispatchers.IO) {
            trackIds.distinct().forEach { id ->
                val track = db.tracks().get(id) ?: return@forEach
                enqueueIfNeeded(track, forcePending = true)
            }
        }
    }

    suspend fun reanalyzeLibrary() {
        val ids = db.tracks().all().filter { needsAnalysis(it, forcePending = true) }.map { it.id }
        if (ids.isEmpty()) {
            if (_gridUpdateNeeded.value) markGridCurrent()
            return
        }
        if (_gridUpdateNeeded.value && !gridUpdateArmed && !_gridUpdateRunning.value) {
            _gridUpdateRunning.value = true
            analyzer.enqueueAll(ids) { left ->
                gridUpdateArmed = true
                gridUpdateSawWork = left > 0
                if (left == 0) {
                    gridUpdateArmed = false
                    gridUpdateSawWork = false
                    markGridCurrent()
                }
            }
            return
        }
        reanalyze(ids)
    }

    private fun onAnalyzerRemaining(count: Int) {
        if (loudnessArmed) {
            if (count > 0) loudnessSawWork = true
            if (loudnessSawWork && count == 0) {
                loudnessArmed = false
                loudnessSawWork = false
                analysisPrefs().edit().putInt(LOUDNESS_VERSION, MixMath.LOUDNESS_VERSION).apply()
            }
        }
        if (!gridUpdateArmed) return
        if (count > 0) gridUpdateSawWork = true
        if (gridUpdateSawWork && count == 0) {
            gridUpdateArmed = false
            gridUpdateSawWork = false
            markGridCurrent()
        }
    }

    /** Older libraries stored the whole-song RMS. Remeasure loudness and whole-track peak once. */
    private suspend fun refreshLoudness() {
        val stored = analysisPrefs().getInt(LOUDNESS_VERSION, 1)
        if (stored >= MixMath.LOUDNESS_VERSION) return
        val ids = db.tracks().all().filter { needsAnalysis(it, forcePending = true) }.map { it.id }
        if (ids.isEmpty()) {
            analysisPrefs().edit().putInt(LOUDNESS_VERSION, MixMath.LOUDNESS_VERSION).apply()
            return
        }
        loudnessArmed = true
        analyzer.enqueueAll(ids) { left ->
            loudnessSawWork = left > 0
            if (left == 0) {
                loudnessArmed = false
                loudnessSawWork = false
                analysisPrefs().edit().putInt(LOUDNESS_VERSION, MixMath.LOUDNESS_VERSION).apply()
            }
        }
    }

    private fun markGridCurrent() {
        analysisPrefs().edit().putInt(BEAT_GRID_VERSION, BeatGrid.VERSION).apply()
        _gridUpdateRunning.value = false
        _gridUpdateNeeded.value = false
    }

    private fun analysisPrefs() =
        context.getSharedPreferences("weddingcue_analysis", Context.MODE_PRIVATE)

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

    private suspend fun storeFound(folderUri: String, found: List<TrackEntity>, dropMissingMedia: Boolean) {
        libraryLock.withLock {
            val unique = uniqueTabletFiles(found)
            for (track in unique) rememberTabletTrack(track)
            collapseTabletDuplicates()
            if (!dropMissingMedia) return@withLock
            val gone = ArrayList<String>()
            for (id in db.tracks().idsInFolder(folderUri)) {
                val stored = db.tracks().get(id) ?: continue
                val stillPresent = unique.any { foundTrack ->
                    sameTabletFile(stored.fileName, stored.sizeBytes, foundTrack.fileName, foundTrack.sizeBytes)
                }
                if (stillPresent) continue
                val uri = stored.playUri
                val picked = uri != null && !uri.startsWith("content://media/") && uriExists(uri)
                if (!picked) gone += id
            }
            forgetTracks(gone)
        }
    }

    /**
     * Same file name and size is the same tablet song, even when MediaStore
     * or another folder hands back a different URI.
     */
    private suspend fun rememberTabletTrack(track: TrackEntity): String {
        val sameId = db.tracks().get(track.id)
        val twin = sameId ?: findTabletTwin(track)
        if (twin != null && twin.id != track.id && uriAlive(twin.playUri)) {
            enqueueIfNeeded(twin)
            return twin.id
        }
        val kept = if (twin != null && twin.id != track.id) twin else sameId
        val changed = kept != null && TrackFileStatus.fileChanged(
            track.sizeBytes,
            track.modifiedMs,
            kept.sizeBytes,
            kept.modifiedMs,
        )
        val stored = track.copy(
            id = kept?.id ?: track.id,
            bpm = kept?.bpm,
            firstBeatMs = kept?.firstBeatMs,
            rms = kept?.rms,
            peak = kept?.peak,
            analysisState = if (changed) "none" else kept?.analysisState ?: "none",
            musicalKey = kept?.musicalKey,
            downbeatBeatIndex = kept?.downbeatBeatIndex ?: 0,
            downbeatConfident = kept?.downbeatConfident ?: true,
            tempoStable = kept?.tempoStable ?: true,
            gridLocked = kept?.gridLocked ?: false,
            fileStatus = when {
                kept == null || changed -> TrackFileStatus.PENDING
                else -> kept.fileStatus
            },
            fileStatusReason = if (kept == null || changed) null else kept.fileStatusReason,
            checkedSizeBytes = if (changed) 0L else kept?.checkedSizeBytes ?: 0L,
            checkedModifiedMs = if (changed) 0L else kept?.checkedModifiedMs ?: 0L,
        )
        db.tracks().upsert(stored)
        if (kept != null && kept.id != track.id) {
            copyWaveform(kept.id, stored.id)
            retargetLists(kept.id, stored.id, stored.playUri)
        }
        enqueueIfNeeded(stored)
        return stored.id
    }

    private suspend fun findTabletTwin(track: TrackEntity): TrackEntity? {
        val twins = db.tracks().all().filter { other ->
            other.source == "tablet" &&
                other.id != track.id &&
                sameTabletFile(other.fileName, other.sizeBytes, track.fileName, track.sizeBytes)
        }
        return twins.reduceOrNull { best, next -> preferredTabletCopy(best, next, ::uriAlive) }
    }

    private suspend fun collapseTabletDuplicates() {
        val remaining = db.tracks().all().filter { it.source == "tablet" }.toMutableList()
        while (remaining.isNotEmpty()) {
            val track = remaining.removeAt(0)
            val twins = remaining.filter { sameTabletFile(it.fileName, it.sizeBytes, track.fileName, track.sizeBytes) }
            if (twins.isEmpty()) continue
            remaining.removeAll(twins.toSet())
            var kept = track
            for (twin in twins) {
                val current = db.tracks().get(kept.id) ?: kept
                val other = db.tracks().get(twin.id) ?: twin
                kept = preferredTabletCopy(current, other, ::uriAlive)
                val dropped = if (kept.id == current.id) other else current
                mergeTabletCopy(kept, dropped)
                kept = db.tracks().get(kept.id) ?: kept
            }
        }
    }

    private suspend fun mergeTabletCopy(kept: TrackEntity, dropped: TrackEntity) {
        var survivor = kept
        if (!uriAlive(survivor.playUri) && uriAlive(dropped.playUri)) {
            survivor = survivor.copy(
                playUri = dropped.playUri,
                folderUri = dropped.folderUri ?: survivor.folderUri,
                readable = dropped.readable,
            )
        }
        if (survivor.bpm == null && dropped.bpm != null) {
            survivor = survivor.copy(
                bpm = dropped.bpm,
                firstBeatMs = dropped.firstBeatMs,
                rms = dropped.rms,
                peak = dropped.peak,
                analysisState = dropped.analysisState,
                musicalKey = dropped.musicalKey ?: survivor.musicalKey,
                downbeatBeatIndex = dropped.downbeatBeatIndex,
                downbeatConfident = dropped.downbeatConfident,
                tempoStable = dropped.tempoStable,
                gridLocked = dropped.gridLocked || survivor.gridLocked,
                durationMs = if (survivor.durationMs > 0L) survivor.durationMs else dropped.durationMs,
                fileStatus = dropped.fileStatus,
                fileStatusReason = dropped.fileStatusReason,
                checkedSizeBytes = dropped.checkedSizeBytes,
                checkedModifiedMs = dropped.checkedModifiedMs,
            )
        } else if (survivor.musicalKey == null && dropped.musicalKey != null) {
            survivor = survivor.copy(musicalKey = dropped.musicalKey)
        }
        db.tracks().upsert(survivor)
        copyWaveform(dropped.id, survivor.id)
        val keptSlots = db.cues().forTrack(survivor.id).map { it.slot }.toHashSet()
        for (cue in db.cues().forTrack(dropped.id)) {
            if (cue.slot !in keptSlots) db.cues().upsert(cue.copy(trackId = survivor.id))
        }
        retargetLists(dropped.id, survivor.id, survivor.playUri)
        db.cues().deleteTrack(dropped.id)
        WaveformStore.file(context, dropped.id).delete()
        db.tracks().delete(dropped.id)
        enqueueIfNeeded(survivor)
    }

    private suspend fun retargetLists(droppedId: String, keptId: String, playUri: String?) {
        if (droppedId == keptId) return
        val playlists = LinkedHashSet<String>()
        for (entry in db.playlists().entriesForTrack(droppedId)) {
            playlists += entry.playlistId
            val already = db.playlists().trackIds(entry.playlistId).contains(keptId)
            if (already) db.playlists().deleteEntry(entry.entryId)
            else db.playlists().retargetEntry(entry.entryId, keptId, playUri)
        }
        for (playlistId in playlists) reindexPlaylist(playlistId)
        for (entry in db.queue().entriesForTrack(droppedId)) {
            db.queue().retarget(entry.entryId, keptId, playUri)
        }
        onListsChanged?.invoke()
    }

    private fun copyWaveform(fromId: String, toId: String) {
        if (fromId == toId) return
        val source = WaveformStore.file(context, fromId)
        val target = WaveformStore.file(context, toId)
        if (source.exists() && source.length() >= 20 && (!target.exists() || target.length() < 20)) {
            runCatching { source.copyTo(target, overwrite = true) }
        }
    }

    private fun uriAlive(value: String?): Boolean = value != null && uriExists(value)

    private suspend fun forgetTracks(ids: Collection<String>) {
        if (ids.isEmpty()) return
        forgetListEntries(ids)
        for (id in ids) {
            db.cues().deleteTrack(id)
            WaveformStore.file(context, id).delete()
            db.tracks().delete(id)
        }
    }

    private suspend fun forgetListEntries(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val playlists = LinkedHashSet<String>()
        for (id in ids) {
            playlists.addAll(db.playlists().playlistIdsWithTrack(id))
            db.playlists().deleteEntriesForTrack(id)
            db.queue().deleteForTrack(id)
        }
        for (playlistId in playlists) reindexPlaylist(playlistId)
        reindexQueue()
        onListsChanged?.invoke()
    }

    private suspend fun removeTrackFromLists(trackId: String) {
        forgetListEntries(listOf(trackId))
    }

    private suspend fun reindexPlaylist(playlistId: String) {
        db.playlists().entries(playlistId).forEachIndexed { index, entry ->
            if (entry.position != index) db.playlists().updatePosition(entry.entryId, index)
        }
    }

    private suspend fun reindexQueue() {
        db.queue().entries().forEachIndexed { index, entry ->
            if (entry.position != index) db.queue().updatePosition(entry.entryId, index)
        }
    }

    private fun queryDeviceAudio(): List<TrackEntity> {
        val out = LinkedHashMap<String, TrackEntity>()
        collectAudio(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, out)
        runCatching { collectAudio(MediaStore.Downloads.EXTERNAL_CONTENT_URI, out) }
        return out.values.toList()
    }

    private fun collectAudio(collection: Uri, out: MutableMap<String, TrackEntity>) {
        val cursor = runCatching {
            context.contentResolver.query(collection, AUDIO_COLUMNS, null, null, null)
        }.getOrNull() ?: runCatching {
            context.contentResolver.query(
                collection,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.SIZE,
                ),
                null,
                null,
                null,
            )
        }.getOrNull() ?: return
        cursor.use {
            val idCol = it.getColumnIndex(MediaStore.MediaColumns._ID)
            val nameCol = it.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeCol = it.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val sizeCol = it.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val titleCol = it.getColumnIndex(MediaStore.MediaColumns.TITLE)
            val durationCol = it.getColumnIndex(MediaStore.MediaColumns.DURATION)
            val artistCol = it.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val modifiedCol = it.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            if (idCol < 0 || nameCol < 0) return
            while (it.moveToNext()) {
                val name = it.getString(nameCol) ?: continue
                val mime = if (mimeCol >= 0) it.getString(mimeCol) else null
                if (!isAudio(name, mime)) continue
                val uri = ContentUris.withAppendedId(collection, it.getLong(idCol))
                val size = if (sizeCol >= 0) it.getLong(sizeCol) else 0L
                val title = if (titleCol >= 0) it.getString(titleCol) else null
                val artist = cleanArtist(if (artistCol >= 0) it.getString(artistCol) else null)
                val duration = if (durationCol >= 0) it.getLong(durationCol) else 0L
                val modifiedMs = if (modifiedCol >= 0) it.getLong(modifiedCol) * 1000L else 0L
                val fallback = name.substringBeforeLast('.').ifBlank { name }
                val tagged = if (AudioFormats.isAiff(name, mime)) aiffTags(uri) else null
                val meta = Meta(
                    title = tagged?.title ?: title?.takeIf { value -> value.isNotBlank() } ?: fallback,
                    artist = tagged?.artist ?: artist,
                    durationMs = if (duration > 0L) duration else tagged?.durationMs ?: 0L,
                    readable = true,
                )
                val track = contentTrack(uri, name, size, TABLET_LIBRARY, meta, modifiedMs)
                out[track.id] = track
            }
        }
    }

    private fun displayName(uri: Uri): Pair<String, Long> {
        val fallback = uri.lastPathSegment ?: "audio"
        val cursor = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
        }.getOrNull() ?: return fallback to 0L
        cursor.use {
            if (!it.moveToFirst()) return fallback to 0L
            val name = it.getString(0)?.takeIf { value -> value.isNotBlank() } ?: fallback
            val size = if (it.isNull(1)) 0L else it.getLong(1)
            return name to size
        }
    }

    private fun contentTrack(
        uri: Uri,
        name: String,
        size: Long,
        folderUri: String,
        meta: Meta,
        modifiedMs: Long = 0L,
    ): TrackEntity {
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
            sizeBytes = size,
            bpm = null,
            firstBeatMs = null,
            rms = null,
            peak = null,
            analysisState = "none",
            fileStatus = TrackFileStatus.PENDING,
            modifiedMs = modifiedMs,
        )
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
            peak = null,
            analysisState = "none",
            fileStatus = TrackFileStatus.PENDING,
            modifiedMs = file.lastModified(),
        )
    }

    private fun readMeta(uri: Uri, fileName: String): Meta {
        val fallbackTitle = fileName.substringBeforeLast('.').ifBlank { fileName }
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val tagged = if (AudioFormats.isAiff(fileName, mime) || looksLikeAiff(uri)) aiffTags(uri) else null
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = tagged?.title
                ?: retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }
                ?: fallbackTitle
            val artist = tagged?.artist
                ?: cleanArtist(retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST))
            val duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it > 0L }
                ?: tagged?.durationMs
                ?: 0L
            Meta(title, artist, duration, readable = true)
        } catch (_: Exception) {
            if (tagged != null) {
                Meta(tagged.title ?: fallbackTitle, tagged.artist.orEmpty(), tagged.durationMs, readable = true)
            } else {
                Meta(fallbackTitle, "", 0L, readable = false)
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun aiffTags(uri: Uri): AiffTags.Tags? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { AiffTags.read(it) }
        }.getOrNull()
    }

    private fun looksLikeAiff(uri: Uri): Boolean {
        val head = ByteArray(12)
        val got = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                var n = 0
                while (n < head.size) {
                    val read = input.read(head, n, head.size - n)
                    if (read < 0) break
                    n += read
                }
                n
            } ?: 0
        }.getOrDefault(0)
        if (got < 12) return false
        if (String(head, 0, 4, Charsets.US_ASCII) != "FORM") return false
        val form = String(head, 8, 4, Charsets.US_ASCII)
        return form == "AIFF" || form == "AIFC"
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

    private fun cleanArtist(value: String?): String {
        val artist = value?.trim().orEmpty()
        return if (artist.equals("<unknown>", ignoreCase = true)) "" else artist
    }

    private fun isAudio(name: String?, mime: String?): Boolean = AudioFormats.isRecognized(name, mime)

    private data class Meta(
        val title: String,
        val artist: String,
        val durationMs: Long,
        val readable: Boolean,
    )

    suspend fun exportGrids(): File = withContext(Dispatchers.IO) {
        GridExport.write(context, db.tracks().all())
    }

    companion object {
        const val TABLET_LIBRARY = "tablet:library"
        private const val BEAT_GRID_VERSION = "beat_grid_version"
        private const val LOUDNESS_VERSION = "loudness_version"
        private const val FILE_CHECK_VERSION = "file_check_version"
        private val AUDIO_COLUMNS = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.DURATION,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        fun tabletId(uri: Uri): String = "tablet:$uri"
        fun driveId(fileId: String): String = "drive:$fileId"
    }
}

internal enum class GridUpdateChoice { UpToDate, Stamp, Ask }

/** A newer detector asks for a manual full remeasure. An empty library just records the version. */
internal fun gridUpdateChoice(storedVersion: Int, currentVersion: Int, measuredTracks: Int): GridUpdateChoice {
    if (storedVersion >= currentVersion) return GridUpdateChoice.UpToDate
    if (measuredTracks <= 0) return GridUpdateChoice.Stamp
    return GridUpdateChoice.Ask
}

/** Same tablet song: file name, ignoring case, and size when both sizes are known. */
internal fun sameTabletFile(nameA: String, sizeA: Long, nameB: String, sizeB: Long): Boolean {
    if (!nameA.trim().equals(nameB.trim(), ignoreCase = true)) return false
    if (sizeA > 0L && sizeB > 0L) return sizeA == sizeB
    return true
}

internal fun uniqueTabletFiles(tracks: List<TrackEntity>): List<TrackEntity> {
    val kept = ArrayList<TrackEntity>()
    for (track in tracks) {
        if (kept.any { sameTabletFile(it.fileName, it.sizeBytes, track.fileName, track.sizeBytes) }) continue
        kept += track
    }
    return kept
}

internal fun preferredTabletCopy(
    a: TrackEntity,
    b: TrackEntity,
    uriAlive: (String?) -> Boolean,
): TrackEntity {
    val aReady = a.analysisState == "ready" && a.bpm != null
    val bReady = b.analysisState == "ready" && b.bpm != null
    if (aReady != bReady) return if (aReady) a else b
    val aAlive = uriAlive(a.playUri)
    val bAlive = uriAlive(b.playUri)
    if (aAlive != bAlive) return if (aAlive) a else b
    return if (a.id <= b.id) a else b
}

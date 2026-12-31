package app.weddingcue.data

import android.content.Context
import android.net.Uri
import app.weddingcue.audio.OutputRouter
import app.weddingcue.engine.AudioEngine
import app.weddingcue.engine.MixMath
import app.weddingcue.engine.TempoRange
import app.weddingcue.model.CrossfaderCurve
import app.weddingcue.model.DeckPalette
import app.weddingcue.model.KeyNotation
import app.weddingcue.model.MixerState
import app.weddingcue.model.OutputKind
import app.weddingcue.model.QuantizeStep
import app.weddingcue.model.PlayheadPlace
import app.weddingcue.model.WaveformStyle
import app.weddingcue.security.BoundedRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class AnalysisBackup(
    val id: String,
    val bpm: Float?,
    val firstBeatMs: Long?,
    val rms: Float?,
    val state: String,
    val musicalKey: String? = null,
    val peak: Float? = null,
    val fileStatus: String = TrackFileStatus.PENDING,
    val fileStatusReason: String? = null,
)

data class PlaylistBackup(
    val playlist: PlaylistEntity,
    val entries: List<PlaylistEntryEntity>,
)

data class BackupDocument(
    val settings: PersistedSettings,
    val folders: List<FolderEntity>,
    val cues: List<CueEntity>,
    val analysis: List<AnalysisBackup>,
    val playlists: List<PlaylistBackup>,
    val queue: List<QueueEntryEntity>,
)

object BackupCodec {
    const val VERSION = 1

    fun encode(document: BackupDocument): String {
        val root = JSONObject()
        root.put("version", VERSION)
        root.put("app", "WeddingCue")
        root.put("settings", settingsJson(document.settings))
        root.put("folders", JSONArray().apply {
            document.folders.forEach { put(JSONObject().put("treeUri", it.treeUri).put("name", it.name)) }
        })
        root.put("cues", JSONArray().apply {
            document.cues.forEach {
                put(JSONObject().put("trackId", it.trackId).put("slot", it.slot).put("positionMs", it.positionMs))
            }
        })
        root.put("analysis", JSONArray().apply {
            document.analysis.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("bpm", it.bpm ?: JSONObject.NULL)
                        .put("firstBeatMs", it.firstBeatMs ?: JSONObject.NULL)
                        .put("rms", it.rms ?: JSONObject.NULL)
                        .put("peak", it.peak ?: JSONObject.NULL)
                        .put("state", it.state)
                        .put("musicalKey", it.musicalKey ?: JSONObject.NULL)
                        .put("fileStatus", it.fileStatus)
                        .put("fileStatusReason", it.fileStatusReason ?: JSONObject.NULL),
                )
            }
        })
        root.put("playlists", JSONArray().apply {
            document.playlists.forEach { playlist ->
                put(
                    JSONObject()
                        .put("id", playlist.playlist.id)
                        .put("name", playlist.playlist.name)
                        .put("createdAt", playlist.playlist.createdAt)
                        .put("entries", entriesJson(playlist.entries.map { it.toWire() })),
                )
            }
        })
        root.put("queue", entriesJson(document.queue.map { it.toWire() }))
        return root.toString()
    }

    fun decode(raw: String): BackupDocument {
        val root = JSONObject(raw)
        if (root.optInt("version") != VERSION || root.optString("app") != "WeddingCue") {
            error("unsupported backup")
        }
        val settings = settingsOf(root.getJSONObject("settings"))
        val folders = root.getJSONArray("folders").objects().map {
            FolderEntity(it.getString("treeUri"), it.optString("name"))
        }
        val cues = root.getJSONArray("cues").objects().map {
            CueEntity(it.getString("trackId"), it.getInt("slot"), it.getLong("positionMs"))
        }
        val analysis = root.getJSONArray("analysis").objects().map {
            AnalysisBackup(
                id = it.getString("id"),
                bpm = it.optFloat("bpm"),
                firstBeatMs = it.optLongOrNull("firstBeatMs"),
                rms = it.optFloat("rms"),
                peak = it.optFloat("peak"),
                state = it.optString("state", "ready"),
                musicalKey = if (it.has("musicalKey") && !it.isNull("musicalKey")) it.getString("musicalKey") else null,
                fileStatus = TrackFileStatus.normalize(
                    if (it.has("fileStatus") && !it.isNull("fileStatus")) it.getString("fileStatus") else TrackFileStatus.PENDING,
                ),
                fileStatusReason = if (it.has("fileStatusReason") && !it.isNull("fileStatusReason")) {
                    it.getString("fileStatusReason")
                } else {
                    null
                },
            )
        }
        val playlists = root.getJSONArray("playlists").objects().map { playlist ->
            PlaylistBackup(
                playlist = PlaylistEntity(
                    playlist.getString("id"),
                    playlist.getString("name"),
                    playlist.optLong("createdAt"),
                ),
                entries = playlist.getJSONArray("entries").objects().map { entry ->
                    entry.toPlaylistEntry(playlist.getString("id"))
                },
            )
        }
        val queue = root.getJSONArray("queue").objects().mapIndexed { index, entry -> entry.toQueueEntry(index) }
        return BackupDocument(settings, folders, cues, analysis, playlists, queue)
    }

    private fun settingsJson(settings: PersistedSettings): JSONObject {
        val mixer = settings.mixer
        return JSONObject()
            .put("language", settings.language)
            .put("darkTheme", settings.darkTheme)
            .put("keepAwake", settings.keepAwake)
            .put("runInBackground", settings.runInBackground)
            .put("outputKind", settings.outputKind.name)
            .put("outputDeviceId", settings.outputDeviceId)
            .put("autoSync", settings.autoSync)
            .put("playlistAutoMix", settings.playlistAutoMix)
            .put("queueAutoMix", settings.queueAutoMix)
            .put("playlistLoop", settings.playlistLoop)
            .put("playlistOverlap", settings.playlistOverlap)
            .put("queueOverlap", settings.queueOverlap)
            .put("autoGainDb", settings.autoGainDb)
            .put("smartCue", settings.smartCue)
            .put("gateCue", settings.gateCue)
            .put("quantize", settings.quantize)
            .put("quantizeStep", settings.quantizeStep.name)
            .put("isolator", settings.isolator)
            .put("masterControlsSystemVolume", settings.masterControlsSystemVolume)
            .put("deckColorA", settings.deckColorA)
            .put("deckColorB", settings.deckColorB)
            .put("ejectLock", settings.ejectLock)
            .put("keyNotation", settings.keyNotation.name)
            .put("crossfaderCurve", settings.crossfaderCurve.name)
            .put("waveformStyle", settings.waveformStyle.name)
            .put("playheadPlace", settings.playheadPlace.name)
            .put("resetTempoOnLoad", settings.resetTempoOnLoad)
            .put("tempoRangeA", settings.tempoRangeA.name)
            .put("tempoRangeB", settings.tempoRangeB.name)
            .put("masterTempoA", settings.masterTempoA)
            .put("masterTempoB", settings.masterTempoB)
            .put("invertTempoFader", settings.invertTempoFader)
            .put("glideTempoAfterMix", settings.glideTempoAfterMix)
            .put(
                "mixer",
                JSONObject()
                    .put("gainAutoA", mixer.gainAutoA)
                    .put("gainAutoB", mixer.gainAutoB)
                    .put("gainKnobA", mixer.gainKnobA.toDouble())
                    .put("gainKnobB", mixer.gainKnobB.toDouble())
                    .put("eqHiA", mixer.eqHiA.toDouble())
                    .put("eqMidA", mixer.eqMidA.toDouble())
                    .put("eqLowA", mixer.eqLowA.toDouble())
                    .put("eqHiB", mixer.eqHiB.toDouble())
                    .put("eqMidB", mixer.eqMidB.toDouble())
                    .put("eqLowB", mixer.eqLowB.toDouble())
                    .put("channelA", mixer.channelA.toDouble())
                    .put("channelB", mixer.channelB.toDouble())
                    .put("crossfader", mixer.crossfader.toDouble())
                    .put("master", mixer.master.toDouble()),
            )
    }

    private fun settingsOf(json: JSONObject): PersistedSettings {
        val mixer = json.getJSONObject("mixer")
        return PersistedSettings(
            language = json.optString("language", "system"),
            darkTheme = json.optBoolean("darkTheme", true),
            keepAwake = json.optBoolean("keepAwake", false),
            runInBackground = json.optBoolean("runInBackground", true),
            outputKind = OutputKind.entries.firstOrNull { it.name == json.optString("outputKind") } ?: OutputKind.TABLET,
            outputDeviceId = json.optInt("outputDeviceId", -1),
            autoSync = json.optBoolean("autoSync", false),
            playlistAutoMix = json.optBoolean("playlistAutoMix", false),
            queueAutoMix = json.optBoolean("queueAutoMix", false),
            playlistLoop = json.optBoolean("playlistLoop", false),
            playlistOverlap = json.optInt("playlistOverlap", 8),
            queueOverlap = json.optInt("queueOverlap", 8),
            autoGainDb = MixMath.clampAutoGainDb(json.optInt("autoGainDb", MixMath.DEFAULT_AUTO_GAIN_DB)),
            smartCue = json.optBoolean("smartCue", false),
            gateCue = json.optBoolean("gateCue", false),
            quantize = json.optBoolean("quantize", true),
            quantizeStep = QuantizeStep.fromStored(json.optString("quantizeStep", QuantizeStep.BEAT.name)),
            isolator = json.optBoolean("isolator", false),
            masterControlsSystemVolume = json.optBoolean("masterControlsSystemVolume", false),
            deckColorA = json.optInt("deckColorA", DeckPalette.DEFAULT_A),
            deckColorB = json.optInt("deckColorB", DeckPalette.DEFAULT_B),
            ejectLock = json.optBoolean("ejectLock", true),
            keyNotation = KeyNotation.fromStored(json.optString("keyNotation", KeyNotation.CAMELOT.name)),
            crossfaderCurve = CrossfaderCurve.fromStored(
                json.optString("crossfaderCurve", CrossfaderCurve.SLOW_FADE.name),
            ),
            waveformStyle = WaveformStyle.entries.firstOrNull {
                it.name == json.optString("waveformStyle", WaveformStyle.THREE_BAND.name)
            } ?: WaveformStyle.THREE_BAND,
            playheadPlace = PlayheadPlace.entries.firstOrNull {
                it.name == json.optString("playheadPlace", PlayheadPlace.CENTER.name)
            } ?: PlayheadPlace.CENTER,
            resetTempoOnLoad = json.optBoolean("resetTempoOnLoad", true),
            tempoRangeA = TempoRange.entries.firstOrNull {
                it.name == json.optString("tempoRangeA", TempoRange.R10.name)
            } ?: TempoRange.R10,
            tempoRangeB = TempoRange.entries.firstOrNull {
                it.name == json.optString("tempoRangeB", TempoRange.R10.name)
            } ?: TempoRange.R10,
            masterTempoA = json.optBoolean("masterTempoA", true),
            masterTempoB = json.optBoolean("masterTempoB", true),
            invertTempoFader = json.optBoolean("invertTempoFader", true),
            glideTempoAfterMix = json.optBoolean("glideTempoAfterMix", false),
            mixer = MixerState(
                gainAutoA = mixer.optBoolean("gainAutoA", true),
                gainAutoB = mixer.optBoolean("gainAutoB", true),
                gainKnobA = mixer.optDouble("gainKnobA", 0.5).toFloat(),
                gainKnobB = mixer.optDouble("gainKnobB", 0.5).toFloat(),
                eqHiA = mixer.optDouble("eqHiA", 0.0).toFloat(),
                eqMidA = mixer.optDouble("eqMidA", 0.0).toFloat(),
                eqLowA = mixer.optDouble("eqLowA", 0.0).toFloat(),
                eqHiB = mixer.optDouble("eqHiB", 0.0).toFloat(),
                eqMidB = mixer.optDouble("eqMidB", 0.0).toFloat(),
                eqLowB = mixer.optDouble("eqLowB", 0.0).toFloat(),
                channelA = mixer.optDouble("channelA", 1.0).toFloat(),
                channelB = mixer.optDouble("channelB", 1.0).toFloat(),
                crossfader = mixer.optDouble("crossfader", 0.5).toFloat(),
                master = mixer.optDouble("master", 0.75).toFloat(),
            ),
        )
    }

    private fun entriesJson(entries: List<WireEntry>): JSONArray = JSONArray().apply {
        entries.forEach { entry ->
            put(
                JSONObject()
                    .put("entryId", entry.entryId)
                    .put("position", entry.position)
                    .put("addedOrder", entry.addedOrder)
                    .put("defaultOrder", entry.defaultOrder)
                    .put("trackId", entry.trackId)
                    .put("title", entry.title)
                    .put("artist", entry.artist)
                    .put("fileName", entry.fileName)
                    .put("durationMs", entry.durationMs)
                    .put("playUri", entry.playUri ?: JSONObject.NULL)
                    .put("source", entry.source),
            )
        }
    }
}

private data class WireEntry(
    val entryId: String,
    val position: Int,
    val addedOrder: Int,
    val defaultOrder: Int,
    val trackId: String,
    val title: String,
    val artist: String,
    val fileName: String,
    val durationMs: Long,
    val playUri: String?,
    val source: String,
)

private fun PlaylistEntryEntity.toWire() =
    WireEntry(entryId, position, addedOrder, defaultOrder, trackId, title, artist, fileName, durationMs, playUri, source)

private fun QueueEntryEntity.toWire() =
    WireEntry(entryId, position, position, position, trackId, title, artist, fileName, durationMs, playUri, source)

private fun JSONObject.toPlaylistEntry(playlistId: String): PlaylistEntryEntity {
    val position = optInt("position")
    val addedOrder = if (has("addedOrder")) optInt("addedOrder") else position
    val defaultOrder = if (has("defaultOrder")) optInt("defaultOrder") else position
    return PlaylistEntryEntity(
        entryId = getString("entryId"),
        playlistId = playlistId,
        position = position,
        addedOrder = addedOrder,
        defaultOrder = defaultOrder,
        trackId = getString("trackId"),
        title = optString("title"),
        artist = optString("artist"),
        fileName = optString("fileName"),
        durationMs = optLong("durationMs"),
        playUri = optStringOrNull("playUri"),
        source = optString("source"),
    )
}

private fun JSONObject.toQueueEntry(index: Int) = QueueEntryEntity(
    entryId = getString("entryId"),
    position = optInt("position", index),
    trackId = getString("trackId"),
    title = optString("title"),
    artist = optString("artist"),
    fileName = optString("fileName"),
    durationMs = optLong("durationMs"),
    playUri = optStringOrNull("playUri"),
    source = optString("source"),
)

private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

private fun JSONObject.optStringOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else getString(key)

private fun JSONObject.optFloat(key: String): Float? =
    if (!has(key) || isNull(key)) null else getDouble(key).toFloat()

private fun JSONObject.optLongOrNull(key: String): Long? =
    if (!has(key) || isNull(key)) null else getLong(key)

class SettingsBackup(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val engine: AudioEngine,
    private val outputs: OutputRouter,
) {
    suspend fun exportJson(): String = withContext(Dispatchers.IO) {
        val playlists = db.playlists().all().map { playlist ->
            PlaylistBackup(playlist, db.playlists().entries(playlist.id))
        }
        val analysis = db.tracks().all().map {
            AnalysisBackup(
                it.id,
                it.bpm,
                it.firstBeatMs,
                it.rms,
                it.analysisState,
                it.musicalKey,
                it.peak,
                it.fileStatus,
                it.fileStatusReason,
            )
        }
        BackupCodec.encode(
            BackupDocument(
                settings = settings.snapshot(),
                folders = db.folders().all(),
                cues = db.cues().all(),
                analysis = analysis,
                playlists = playlists,
                queue = db.queue().entries(),
            ),
        )
    }

    suspend fun restoreJson(raw: String) {
        if (raw.toByteArray(Charsets.UTF_8).size > BoundedRead.MAX_TEXT_BYTES) error("too-large")
        val document = withContext(Dispatchers.IO) { BackupCodec.decode(raw) }
        withContext(Dispatchers.Main) { settings.replace(document.settings) }
        withContext(Dispatchers.IO) { writeLibrary(document) }
        withContext(Dispatchers.Main) {
            engine.reloadSavedSettings()
            engine.onListsChanged()
            outputs.restoreSaved()
        }
    }

    suspend fun resetToFactory() {
        val language = settings.snapshot().language
        withContext(Dispatchers.Main) {
            settings.replace(PersistedSettings.factory(language = language))
            engine.reloadSavedSettings()
            outputs.restoreSaved()
        }
    }

    suspend fun writeToTablet(uri: Uri, json: String) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(json.toByteArray(Charsets.UTF_8))
        } ?: error("unwritable")
    }

    suspend fun readFromTablet(uri: Uri): String = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { BoundedRead.text(it) } ?: error("unreadable")
    }

    private suspend fun writeLibrary(document: BackupDocument) {
        val wanted = document.folders.map { it.treeUri }.toSet()
        for (folder in db.folders().all()) {
            if (folder.treeUri !in wanted) library.removeFolder(folder.treeUri)
        }
        for (folder in document.folders) {
            val uri = Uri.parse(folder.treeUri)
            if (uri.scheme != "content" || uri.authority.isNullOrBlank()) continue
            if (db.folders().all().none { it.treeUri == folder.treeUri }) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                db.folders().insert(folder)
            }
        }
        db.cues().deleteAll()
        document.cues.forEach { db.cues().upsert(it) }
        for (item in document.analysis) {
            val existing = db.tracks().get(item.id)
            if (existing == null) {
                db.tracks().upsert(
                    TrackEntity(
                        id = item.id,
                        title = "",
                        artist = "",
                        fileName = "",
                        durationMs = 0L,
                        source = "backup",
                        playUri = null,
                        folderUri = null,
                        driveFileId = null,
                        downloaded = false,
                        readable = false,
                        sizeBytes = 0L,
                        bpm = item.bpm,
                        firstBeatMs = item.firstBeatMs,
                        rms = item.rms,
                        peak = item.peak,
                        analysisState = item.state,
                        musicalKey = item.musicalKey,
                        fileStatus = item.fileStatus,
                        fileStatusReason = item.fileStatusReason,
                    ),
                )
            } else {
                db.tracks().updateAnalysis(
                    id = item.id,
                    bpm = item.bpm,
                    firstBeatMs = item.firstBeatMs,
                    rms = item.rms,
                    peak = item.peak,
                    state = item.state,
                    readable = existing.readable,
                    durationMs = existing.durationMs,
                    musicalKey = item.musicalKey,
                    downbeatBeatIndex = existing.downbeatBeatIndex,
                    downbeatConfident = existing.downbeatConfident,
                    tempoStable = existing.tempoStable,
                    gridLocked = existing.gridLocked,
                    fileStatus = item.fileStatus,
                    fileStatusReason = item.fileStatusReason,
                    checkedSizeBytes = existing.checkedSizeBytes,
                    checkedModifiedMs = existing.checkedModifiedMs,
                )
            }
        }
        db.playlists().deleteAllEntries()
        db.playlists().deleteAll()
        for (playlist in document.playlists) {
            db.playlists().insert(playlist.playlist)
            playlist.entries.forEach { db.playlists().insertEntry(it) }
        }
        db.queue().clear()
        document.queue.forEach { db.queue().insert(it) }
        library.rescanAll()
    }
}

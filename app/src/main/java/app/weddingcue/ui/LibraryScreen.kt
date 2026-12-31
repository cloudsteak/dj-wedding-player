package app.weddingcue.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.data.LibraryRepository
import app.weddingcue.data.TrackEntity
import app.weddingcue.data.TrackFileStatus
import app.weddingcue.drive.DriveEntry
import app.weddingcue.engine.LibraryArea
import app.weddingcue.engine.LoadPlace
import app.weddingcue.model.DeckId
import kotlinx.coroutines.launch

private enum class LibraryTab { TABLET, DRIVE, DOWNLOADED }

@Composable
fun LibraryScreen(
    targetDeck: DeckId?,
    playlistId: String?,
    focusTrack: Boolean,
    onBack: () -> Unit,
    onPlayer: () -> Unit,
    onLoaded: () -> Unit,
) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val focused = remember {
        if (focusTrack) graph.engine.loadPlace.value as? LoadPlace.Library else null
    }
    var tab by remember {
        mutableStateOf(
            when (focused?.area) {
                LibraryArea.DRIVE -> LibraryTab.DRIVE
                LibraryArea.TABLET -> LibraryTab.TABLET
                else -> LibraryTab.DOWNLOADED
            },
        )
    }
    LaunchedEffect(focused?.folderId, focused?.area) {
        val place = focused ?: return@LaunchedEffect
        if (place.area == LibraryArea.DRIVE && place.folderId != null) {
            graph.drive.reveal(place.folderId, place.folderName.orEmpty())
        }
    }
    var query by remember { mutableStateOf("") }
    var folderToRemove by remember { mutableStateOf<String?>(null) }
    var pickPlaylistFor by remember { mutableStateOf<List<TrackEntity>?>(null) }
    var pendingDuplicates by remember { mutableStateOf<PendingDuplicates?>(null) }
    val folders by graph.library.folders().collectAsState(initial = emptyList())
    val scanning by graph.library.scanning.collectAsState()
    val playlists by graph.lists.summaries().collectAsState(initial = emptyList())
    fun addToPlaylist(id: String, tracks: List<TrackEntity>, popAfter: Boolean) {
        scope.launch {
            val fresh = ArrayList<TrackEntity>()
            val duplicates = ArrayList<TrackEntity>()
            for (track in tracks) {
                if (graph.lists.containsTrack(id, track.id)) duplicates.add(track) else fresh.add(track)
            }
            fresh.forEach { graph.lists.addTrack(id, it) }
            if (fresh.isNotEmpty()) graph.engine.onListsChanged()
            if (duplicates.isNotEmpty()) {
                pendingDuplicates = PendingDuplicates(id, duplicates, popAfter)
            } else if (popAfter) {
                onBack()
            }
        }
    }
    fun offerPlaylist(tracks: List<TrackEntity>) {
        val target = playlistId
        if (target != null) {
            addToPlaylist(target, tracks, popAfter = true)
        } else {
            pickPlaylistFor = tracks
        }
    }
    ScreenColumn(onOpenPlayer = onPlayer) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val driveState by graph.drive.state.collectAsState()
            val downloadedLabel = if (driveState.jobs.isNotEmpty()) {
                stringResource(R.string.source_downloaded) + " (" + driveState.jobs.size + ")"
            } else {
                stringResource(R.string.source_downloaded)
            }
            LibraryHeader(
                tab = tab,
                downloadedLabel = downloadedLabel,
                query = query,
                driveEmail = driveState.email,
                onBack = onBack,
                onTab = { tab = it },
                onQuery = { query = it },
                onReanalyze = { scope.launch { graph.library.reanalyzeLibrary() } },
                onDisconnect = graph.drive::disconnect,
            )
            AnalysisProgress()
            EngineBanner()
            if (targetDeck != null) Text(stringResource(R.string.load_on_deck, targetDeck.name))
            if (playlistId != null) {
                val playlistName = playlists.firstOrNull { it.id == playlistId }?.name
                if (playlistName != null) {
                    Text(
                        stringResource(R.string.adding_to_playlist, playlistName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            when (tab) {
                LibraryTab.TABLET -> TabletPane(
                    folders = folders.map { it.treeUri to it.name },
                    scanning = scanning,
                    query = query,
                    targetDeck = targetDeck,
                    playlistTarget = playlistId != null,
                    focusTrackId = focused?.takeIf { it.area == LibraryArea.TABLET }?.trackId,
                    onRemove = { folderToRemove = it },
                    onLoad = { track, deck ->
                        graph.engine.rememberLoad(
                            LoadPlace.Library(track.id, LibraryArea.TABLET, track.folderUri, null),
                        )
                        graph.engine.loadTrack(deck, track.id)
                        if (TrackFileStatus.normalize(track.fileStatus) == TrackFileStatus.OK) onLoaded()
                    },
                    onQueue = { tracks ->
                        scope.launch {
                            tracks.forEach { graph.lists.addToQueue(it) }
                            if (tracks.isNotEmpty()) graph.engine.onListsChanged()
                        }
                    },
                    onPlaylist = { offerPlaylist(it) },
                    onReanalyze = { graph.library.requestAnalysis(it.id) },
                )
                LibraryTab.DRIVE -> DrivePane(
                    query = query,
                    targetDeck = targetDeck,
                    focusFileId = focused?.takeIf { it.area == LibraryArea.DRIVE }?.trackId?.removePrefix("drive:"),
                    playlistTarget = playlistId != null,
                    onLoad = { id, deck ->
                        val folder = graph.drive.currentFolder()
                        graph.engine.rememberLoad(
                            LoadPlace.Library(id, LibraryArea.DRIVE, folder.first, folder.second),
                        )
                        graph.engine.loadTrack(deck, id)
                        scope.launch {
                            val track = graph.library.track(id)
                            if (TrackFileStatus.normalize(track?.fileStatus) == TrackFileStatus.OK) onLoaded()
                        }
                    },
                    onQueue = { entries ->
                        scope.launch {
                            entries.forEach { entry ->
                                val track = graph.library.ensureDriveTrack(entry.id, entry.name, entry.sizeBytes, null, entry.downloaded)
                                graph.lists.addToQueue(track)
                            }
                            if (entries.isNotEmpty()) graph.engine.onListsChanged()
                        }
                    },
                    onPlaylist = { entries ->
                        scope.launch {
                            val tracks = entries.map { entry ->
                                graph.library.ensureDriveTrack(entry.id, entry.name, entry.sizeBytes, null, entry.downloaded)
                            }
                            offerPlaylist(tracks)
                        }
                    },
                )
                LibraryTab.DOWNLOADED -> DownloadedPane(
                    query = query,
                    focusTrackId = focused?.takeIf { it.area == LibraryArea.DOWNLOADED }?.trackId,
                    playlistTarget = playlistId != null,
                    onLoad = { track, deck ->
                        graph.engine.rememberLoad(
                            LoadPlace.Library(track.id, LibraryArea.DOWNLOADED, null, null),
                        )
                        graph.engine.loadTrack(deck, track.id)
                        if (TrackFileStatus.normalize(track.fileStatus) == TrackFileStatus.OK) onLoaded()
                    },
                    onDelete = { track ->
                        scope.launch { graph.library.deleteDownload(track.id) }
                    },
                    onQueue = { tracks ->
                        scope.launch {
                            tracks.forEach { graph.lists.addToQueue(it) }
                            if (tracks.isNotEmpty()) graph.engine.onListsChanged()
                        }
                    },
                    onPlaylist = { offerPlaylist(it) },
                    onReanalyze = { graph.library.requestAnalysis(it.id) },
                )
            }
        }
    }
    folderToRemove?.let { uri ->
        ConfirmDialog(
            body = stringResource(R.string.remove_folder_body),
            onConfirm = {
                scope.launch { graph.library.removeFolder(uri) }
                folderToRemove = null
            },
            onDismiss = { folderToRemove = null },
        )
    }
    pickPlaylistFor?.let { tracks ->
        PlaylistPickDialog(
            tracks = tracks,
            playlists = playlists,
            onPick = { id ->
                pickPlaylistFor = null
                addToPlaylist(id, tracks, popAfter = false)
            },
            onCreate = { name ->
                scope.launch {
                    val id = graph.lists.create(name)
                    tracks.forEach { graph.lists.addTrack(id, it) }
                    if (tracks.isNotEmpty()) graph.engine.onListsChanged()
                }
                pickPlaylistFor = null
            },
            onDismiss = { pickPlaylistFor = null },
        )
    }
    pendingDuplicates?.let { pending ->
        ConfirmDialog(
            body = stringResource(
                if (pending.tracks.size == 1) R.string.duplicate_track_body else R.string.duplicate_tracks_body,
            ),
            onConfirm = {
                scope.launch {
                    pending.tracks.forEach { graph.lists.addTrack(pending.playlistId, it) }
                    if (pending.tracks.isNotEmpty()) graph.engine.onListsChanged()
                    pendingDuplicates = null
                    if (pending.popAfter) onBack()
                }
            },
            onDismiss = {
                pendingDuplicates = null
                if (pending.popAfter) onBack()
            },
        )
    }
}

private data class PendingDuplicates(
    val playlistId: String,
    val tracks: List<TrackEntity>,
    val popAfter: Boolean,
)

@Composable
private fun PlaylistPickDialog(
    tracks: List<TrackEntity>,
    playlists: List<app.weddingcue.data.PlaylistSummary>,
    onPick: (String) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(tracks) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pick_playlist)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (playlists.isEmpty()) Text(stringResource(R.string.empty_playlists))
                playlists.forEach { playlist ->
                    TextButton(onClick = { onPick(playlist.id) }) { Text(playlist.name) }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.playlist_name_hint)) },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name.trim()) },
                enabled = name.isNotBlank(),
            ) { Text(stringResource(R.string.create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ColumnScope.TabletPane(
    folders: List<Pair<String, String>>,
    scanning: Boolean,
    query: String,
    targetDeck: DeckId?,
    playlistTarget: Boolean,
    focusTrackId: String?,
    onRemove: (String) -> Unit,
    onLoad: (TrackEntity, DeckId) -> Unit,
    onQueue: (List<TrackEntity>) -> Unit,
    onPlaylist: (List<TrackEntity>) -> Unit,
    onReanalyze: (TrackEntity) -> Unit,
) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val folderName = stringResource(R.string.tablet_music)
    var notice by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var visibleByFolder by remember { mutableStateOf(mapOf<String, List<TrackEntity>>()) }
    val visibleTracks = folders.flatMap { visibleByFolder[it.first].orEmpty() }
    val chosen = visibleTracks.filter { it.id in selected }
    val selectionState = when {
        visibleTracks.isEmpty() || chosen.isEmpty() -> ToggleableState.Off
        chosen.size == visibleTracks.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    fun toggleAll() {
        val ids = visibleTracks.map { it.id }.toSet()
        selected = if (ids.isNotEmpty() && ids.all { it in selected }) selected - ids else selected + ids
    }
    val denied = stringResource(R.string.tablet_permission_denied)
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            notice = denied
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            notice = null
            val loaded = graph.library.importTabletMusic(folderName)
            if (!loaded) notice = denied
        }
    }
    fun loadTabletMusic() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            scope.launch {
                notice = null
                val loaded = graph.library.importTabletMusic(folderName)
                if (!loaded) notice = denied
            }
        } else {
            audioPermission.launch(Manifest.permission.READ_MEDIA_AUDIO)
        }
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.tablet_music_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { loadTabletMusic() }) { Text(stringResource(R.string.load_tablet_music)) }
            if (scanning) Text(stringResource(R.string.scanning))
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (folders.isEmpty()) Text(stringResource(R.string.empty_library_tablet))
        if (visibleTracks.isNotEmpty()) {
            SelectionToolbar(
                selectionState = selectionState,
                selectedCount = chosen.size,
                onToggleAll = { toggleAll() },
            ) {
                Button(
                    onClick = {
                        onPlaylist(chosen)
                        selected = emptySet()
                    },
                    enabled = chosen.isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (playlistTarget) R.string.add_selected else R.string.to_playlist,
                        ),
                    )
                }
                if (!playlistTarget) {
                    TextButton(
                        onClick = { onQueue(chosen) },
                        enabled = chosen.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.to_queue))
                    }
                }
                val only = chosen.singleOrNull()
                if (only != null && only.readable) {
                    LoadButtons { onLoad(only, it) }
                }
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            folders.forEach { (uri, name) ->
                key(uri) {
                    FolderBlock(
                        uri = uri,
                        name = name,
                        query = query,
                        targetDeck = targetDeck,
                        focusTrackId = focusTrackId,
                        selected = selected,
                        onVisible = { tracks ->
                            if (visibleByFolder[uri] != tracks) {
                                visibleByFolder = visibleByFolder + (uri to tracks)
                            }
                        },
                        onChecked = { id, on ->
                            selected = if (on) selected + id else selected - id
                        },
                        onRemove = { onRemove(uri) },
                        onLoad = onLoad,
                        onReanalyze = onReanalyze,
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderBlock(
    uri: String,
    name: String,
    query: String,
    targetDeck: DeckId?,
    focusTrackId: String?,
    selected: Set<String>,
    onVisible: (List<TrackEntity>) -> Unit,
    onChecked: (String, Boolean) -> Unit,
    onRemove: () -> Unit,
    onLoad: (TrackEntity, DeckId) -> Unit,
    onReanalyze: (TrackEntity) -> Unit,
) {
    val tracks by LocalGraph.current.library.tracksIn(uri).collectAsState(initial = emptyList())
    val shown = tracks.filter { matches(it, query) }
    SideEffect { onVisible(shown) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onRemove) { Text(stringResource(R.string.remove_folder)) }
        }
        shown.forEachIndexed { index, track ->
            FocusAnchor(focused = track.id == focusTrackId) {
                TrackRow(
                    track = track,
                    index = index,
                    targetDeck = targetDeck,
                    showLoad = track.readable,
                    checked = track.id in selected,
                    onChecked = { onChecked(track.id, it) },
                    onLoad = onLoad,
                    onDelete = null,
                    onReanalyze = if (track.readable) {
                        { onReanalyze(track) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.DownloadedPane(
    query: String,
    focusTrackId: String?,
    playlistTarget: Boolean,
    onLoad: (TrackEntity, DeckId) -> Unit,
    onDelete: (TrackEntity) -> Unit,
    onQueue: (List<TrackEntity>) -> Unit,
    onPlaylist: (List<TrackEntity>) -> Unit,
    onReanalyze: (TrackEntity) -> Unit,
) {
    val graph = LocalGraph.current
    val drive by graph.drive.state.collectAsState()
    val jobs = drive.jobs.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
    val tracks = graph.library.downloaded().collectAsState(initial = emptyList()).value
        .filter { matches(it, query) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val chosen = tracks.filter { it.id in selected }
    val selectionState = when {
        tracks.isEmpty() || chosen.isEmpty() -> ToggleableState.Off
        chosen.size == tracks.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    fun toggleAll() {
        val ids = tracks.map { it.id }.toSet()
        selected = if (ids.isNotEmpty() && ids.all { it in selected }) selected - ids else selected + ids
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.storage_line, formatBytes(graph.library.cacheBytes()), formatBytes(graph.library.freeBytes())),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (tracks.isNotEmpty()) {
            SelectionToolbar(
                selectionState = selectionState,
                selectedCount = chosen.size,
                onToggleAll = { toggleAll() },
            ) {
                Button(
                    onClick = {
                        onPlaylist(chosen)
                        selected = emptySet()
                    },
                    enabled = chosen.isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (playlistTarget) R.string.add_selected else R.string.to_playlist,
                        ),
                    )
                }
                if (!playlistTarget) {
                    TextButton(
                        onClick = { onQueue(chosen) },
                        enabled = chosen.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.to_queue))
                    }
                }
                val only = chosen.singleOrNull()
                if (only != null && only.readable && !only.playUri.isNullOrBlank()) {
                    LoadButtons { onLoad(only, it) }
                }
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (jobs.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.downloads_section),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (jobs.any { it.error == null }) {
                        TextButton(onClick = { graph.drive.cancelAllDownloads() }) {
                            Text(stringResource(R.string.download_stop_all))
                        }
                    }
                }
                jobs.forEachIndexed { index, job ->
                    key(job.id) {
                        DownloadJobRow(
                            job = job,
                            index = index,
                            onRetry = { graph.drive.retryDownload(job.id) },
                            onStop = { graph.drive.cancelDownload(job.id) },
                        )
                    }
                }
            }
            if (tracks.isNotEmpty()) {
                if (jobs.isNotEmpty()) {
                    Text(stringResource(R.string.downloaded_section), style = MaterialTheme.typography.titleMedium)
                }
                tracks.forEachIndexed { index, track ->
                    key(track.id) {
                        val focused = track.id == focusTrackId
                        val available = track.readable && !track.playUri.isNullOrBlank()
                        FocusAnchor(focused = focused, highlight = false) {
                            DownloadedTrackRow(
                                track = track,
                                index = index,
                                focused = focused,
                                checked = track.id in selected,
                                available = available,
                                onChecked = { on ->
                                    selected = if (on) selected + track.id else selected - track.id
                                },
                                onDelete = { onDelete(track) },
                                onReanalyze = if (available) {
                                    { onReanalyze(track) }
                                } else {
                                    null
                                },
                                onLoad = if (available) {
                                    { deck -> onLoad(track, deck) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            } else if (jobs.isEmpty()) {
                Text(stringResource(R.string.empty_downloaded))
            }
        }
    }
}

@Composable
private fun DownloadedTrackRow(
    track: TrackEntity,
    index: Int,
    focused: Boolean,
    checked: Boolean,
    available: Boolean,
    onChecked: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onReanalyze: (() -> Unit)?,
    onLoad: ((DeckId) -> Unit)?,
) {
    var confirmRemove by remember { mutableStateOf(false) }
    val graph = LocalGraph.current
    val damagedText = stringResource(R.string.file_damaged)
    val damaged = TrackFileStatus.normalize(track.fileStatus) == TrackFileStatus.DAMAGED
    Row(
        Modifier.fillMaxWidth().background(listRowColor(index, focused)).clickable {
            if (damaged) graph.engine.showBanner(damagedText) else onChecked(!checked)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = { if (damaged) graph.engine.showBanner(damagedText) else onChecked(it) },
        )
        Text(
            track.title,
            modifier = Modifier.weight(1.4f).padding(end = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TrackFacts(track)
        namedArtist(track.artist)?.let { artist ->
            Text(
                artist,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(formatClock(track.durationMs), modifier = Modifier.padding(end = 8.dp), maxLines = 1)
        when {
            damaged -> Text(
                damagedText,
                modifier = Modifier.padding(end = 8.dp),
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            !available -> Text(
                stringResource(R.string.unavailable),
                modifier = Modifier.padding(end = 8.dp),
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (onLoad != null) LoadButtons { deck ->
            if (damaged) graph.engine.showBanner(damagedText) else onLoad(deck)
        }
        if (onReanalyze != null) {
            IconButton(onClick = onReanalyze) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reanalyze_track))
            }
        }
        IconButton(onClick = { confirmRemove = true }) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = stringResource(R.string.delete),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
    if (confirmRemove) {
        ConfirmDialog(
            body = stringResource(R.string.delete_file_body),
            onConfirm = {
                confirmRemove = false
                onDelete()
            },
            onDismiss = { confirmRemove = false },
        )
    }
}

@Composable
private fun DownloadJobRow(
    job: app.weddingcue.drive.DownloadJob,
    index: Int,
    onRetry: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(listRowColor(index))
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                job.name,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                job.error != null -> Text(
                    job.error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                job.active -> Text(
                    stringResource(R.string.download_progress_pct, (job.progress * 100).toInt().coerceIn(0, 100)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> Text(
                    stringResource(R.string.download_waiting_short),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (job.error == null) {
                TextButton(onClick = onStop) { Text(stringResource(R.string.download_stop)) }
            }
        }
        if (job.error != null) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        } else {
            LinearProgressIndicator(
                progress = { if (job.active) job.progress.coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ColumnScope.DrivePane(
    query: String,
    targetDeck: DeckId?,
    focusFileId: String?,
    playlistTarget: Boolean,
    onLoad: (String, DeckId) -> Unit,
    onQueue: (List<DriveEntry>) -> Unit,
    onPlaylist: (List<DriveEntry>) -> Unit,
) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val settings by graph.settings.state.collectAsState()
    val drive by graph.drive.state.collectAsState()
    var selected by remember { mutableStateOf(setOf<String>()) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        graph.drive.onSignInResult(result.data)
    }
    fun startDownloads(entries: List<DriveEntry>) {
        if (settings.runInBackground) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        entries.filter { !it.downloaded }.forEach { graph.drive.download(it) }
    }
    LaunchedEffect(Unit) { graph.drive.refreshAccount() }
    val auth = drive.authIntent
    LaunchedEffect(auth) {
        if (auth != null) {
            graph.drive.consumeAuthIntent()
            signIn.launch(auth)
        }
    }
    val visible = drive.entries.filter { query.isBlank() || it.name.contains(query, true) }
    val folders = visible.filter { it.folder }.distinctBy { it.id }
    val files = visible.filter { !it.folder }.distinctBy { it.id }
    val chosen = files.filter { it.id in selected }
    val selectionState = when {
        files.isEmpty() || chosen.isEmpty() -> ToggleableState.Off
        chosen.size == files.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    fun toggleAll() {
        val ids = files.map { it.id }.toSet()
        selected = if (ids.isNotEmpty() && ids.all { it in selected }) selected - ids else selected + ids
    }
    fun leaveFolder(go: () -> Unit) {
        selected = emptySet()
        go()
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!drive.online) {
            DriveSetupButton()
            Text(stringResource(R.string.drive_need_network))
            return@Column
        }
        if (drive.email == null) {
            DriveSetupButton()
            Button(
                onClick = { signIn.launch(graph.drive.signInIntent()) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.drive_connect))
            }
            drive.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            return@Column
        }
        DriveToolbar(
            folderName = drive.folderName,
            canGoUp = drive.canGoUp,
            selectionState = selectionState,
            selectedCount = chosen.size,
            showSelection = files.isNotEmpty(),
            playlistTarget = playlistTarget,
            downloadEnabled = chosen.any { !it.downloaded },
            actionsEnabled = chosen.isNotEmpty(),
            loadDeck = chosen.singleOrNull()?.takeIf { it.downloaded }?.let { only ->
                { deck: DeckId -> onLoad(LibraryRepository.driveId(only.id), deck) }
            },
            onUp = { leaveFolder(graph.drive::up) },
            onToggleAll = { toggleAll() },
            onDownload = { startDownloads(chosen) },
            onPlaylist = {
                onPlaylist(chosen)
                selected = emptySet()
            },
            onQueue = { onQueue(chosen) },
        )
        drive.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (drive.loading) Text(stringResource(R.string.scanning))
        if (drive.pendingDownloads > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.download_waiting, drive.pendingDownloads),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { graph.drive.cancelAllDownloads() }) {
                    Text(stringResource(R.string.download_stop_all))
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(1),
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(folders, key = { _, entry -> entry.id }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, entry ->
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                        leaveFolder { graph.drive.openFolder(entry.id, entry.name) }
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = listRowColor(index),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            entry.name,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            itemsIndexed(files, key = { _, entry -> entry.id }) { index, entry ->
                FocusAnchor(focused = entry.id == focusFileId) {
                    val job = drive.jobs.firstOrNull { it.id == entry.id }
                    DriveFileRow(
                        entry = entry,
                        index = index,
                        focused = entry.id == focusFileId,
                        checked = entry.id in selected,
                        download = drive.downloads[entry.id],
                        pending = job != null && job.error == null,
                        onChecked = { on ->
                            selected = if (on) selected + entry.id else selected - entry.id
                        },
                        onRetry = { startDownloads(listOf(entry)) },
                        onStop = { graph.drive.cancelDownload(entry.id) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveFileRow(
    entry: DriveEntry,
    index: Int,
    focused: Boolean,
    checked: Boolean,
    download: app.weddingcue.drive.DownloadState?,
    pending: Boolean,
    onChecked: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit,
) {
    var showFullName by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(listRowColor(index, focused))) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .combinedClickable(
                    onClick = { onChecked(!checked) },
                    onLongClick = { showFullName = true },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = onChecked)
            Text(
                entry.name,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                download?.error != null -> {
                    Text(
                        download.error,
                        modifier = Modifier.padding(end = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                pending -> TextButton(onClick = onStop) { Text(stringResource(R.string.download_stop)) }
                entry.downloaded -> Text(
                    stringResource(R.string.source_downloaded),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if ((download != null && download.error == null) || pending) {
            LinearProgressIndicator(
                progress = { download?.progress?.coerceIn(0f, 1f) ?: 0f },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (showFullName) {
        AlertDialog(
            onDismissRequest = { showFullName = false },
            title = { Text(stringResource(R.string.file_full_name)) },
            text = { Text(entry.name) },
            confirmButton = {
                TextButton(onClick = { showFullName = false }) {
                    Text(stringResource(R.string.drive_setup_close))
                }
            },
        )
    }
}

@Composable
private fun TrackRow(
    track: TrackEntity,
    index: Int,
    targetDeck: DeckId?,
    showLoad: Boolean,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    onLoad: (TrackEntity, DeckId) -> Unit,
    onDelete: ((TrackEntity) -> Unit)?,
    onReanalyze: (() -> Unit)? = null,
) {
    val graph = LocalGraph.current
    val damagedText = stringResource(R.string.file_damaged)
    val damaged = TrackFileStatus.normalize(track.fileStatus) == TrackFileStatus.DAMAGED
    Row(
        Modifier.fillMaxWidth().background(listRowColor(index)).clickable {
            if (damaged) graph.engine.showBanner(damagedText) else onChecked(!checked)
        }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = { if (damaged) graph.engine.showBanner(damagedText) else onChecked(it) },
        )
        Text(
            track.title,
            modifier = Modifier.weight(1.4f).padding(end = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TrackFacts(track)
        namedArtist(track.artist)?.let { artist ->
            Text(
                artist,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(formatClock(track.durationMs), modifier = Modifier.padding(end = 8.dp), maxLines = 1)
        when {
            damaged -> Text(
                damagedText,
                modifier = Modifier.padding(end = 8.dp),
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            !track.readable -> Text(
                stringResource(R.string.unreadable),
                modifier = Modifier.padding(end = 8.dp),
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
            )
            !showLoad -> Text(
                stringResource(R.string.unavailable),
                modifier = Modifier.padding(end = 8.dp),
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (showLoad) LoadButtons { deck ->
            if (damaged) graph.engine.showBanner(damagedText) else onLoad(track, deck)
        }
        if (onReanalyze != null) {
            IconButton(onClick = onReanalyze) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reanalyze_track))
            }
        }
        if (onDelete != null) {
            IconButton(onClick = { onDelete(track) }) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.delete),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun TrackFacts(track: TrackEntity) {
    val settings by LocalGraph.current.settings.state.collectAsState()
    track.musicalKey?.let { keyName ->
        Text(settings.keyNotation.format(keyName), modifier = Modifier.padding(end = 8.dp), maxLines = 1)
    }
    track.bpm?.let { bpm ->
        Text(
            stringResource(if (track.tempoStable) R.string.bpm_value else R.string.bpm_unstable, bpm),
            modifier = Modifier.padding(end = 8.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun TabButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val modifier = Modifier.heightIn(min = 48.dp)
    if (selected) {
        Button(onClick = onClick, modifier = modifier) { Text(label, maxLines = 1) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) { Text(label, maxLines = 1) }
    }
}

@Composable
private fun LibraryHeader(
    tab: LibraryTab,
    downloadedLabel: String,
    query: String,
    driveEmail: String?,
    onBack: () -> Unit,
    onTab: (LibraryTab) -> Unit,
    onQuery: (String) -> Unit,
    onReanalyze: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val tabs: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TabButton(stringResource(R.string.source_tablet), tab == LibraryTab.TABLET) { onTab(LibraryTab.TABLET) }
            TabButton(stringResource(R.string.source_drive), tab == LibraryTab.DRIVE) { onTab(LibraryTab.DRIVE) }
            TabButton(downloadedLabel, tab == LibraryTab.DOWNLOADED) { onTab(LibraryTab.DOWNLOADED) }
        }
    }
    val search: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = modifier.heightIn(min = 48.dp),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search)) },
        )
    }
    val reanalyze: @Composable () -> Unit = {
        IconButton(onClick = onReanalyze, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reanalyze_library))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 840.dp) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BackTitle(stringResource(R.string.library), onBack)
                tabs()
                search(Modifier.weight(1f).widthIn(min = 120.dp))
                if (tab == LibraryTab.DRIVE && driveEmail != null) {
                    DriveAccountButton(email = driveEmail, onDisconnect = onDisconnect)
                }
                reanalyze()
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BackTitle(stringResource(R.string.library), onBack)
                    Spacer(Modifier.weight(1f))
                    if (tab == LibraryTab.DRIVE && driveEmail != null) {
                        DriveAccountButton(email = driveEmail, onDisconnect = onDisconnect)
                    }
                    reanalyze()
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tabs()
                    search(Modifier.weight(1f).widthIn(min = 96.dp))
                }
            }
        }
    }
}

@Composable
private fun DriveAccountButton(email: String, onDisconnect: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Filled.AccountCircle, contentDescription = stringResource(R.string.google_account))
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.google_account)) },
            text = { Text(email) },
            confirmButton = {
                TextButton(
                    onClick = {
                        open = false
                        onDisconnect()
                    },
                ) { Text(stringResource(R.string.drive_disconnect)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        open = false
                        setup = true
                    },
                ) { Text(stringResource(R.string.drive_setup_button)) }
            },
        )
    }
    if (setup) DriveSetupDialog(onDismiss = { setup = false })
}

@Composable
private fun SelectionToolbar(
    selectionState: ToggleableState,
    selectedCount: Int,
    onToggleAll: () -> Unit,
    leading: @Composable () -> Unit = {},
    actions: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        leading()
        TriStateCheckbox(state = selectionState, onClick = onToggleAll)
        Text(
            stringResource(R.string.select_all),
            modifier = Modifier.clickable(onClick = onToggleAll),
        )
        Text(
            stringResource(R.string.selected_count, selectedCount),
            modifier = Modifier.padding(start = 8.dp).weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
private fun DriveToolbar(
    folderName: String,
    canGoUp: Boolean,
    selectionState: ToggleableState,
    selectedCount: Int,
    showSelection: Boolean,
    playlistTarget: Boolean,
    downloadEnabled: Boolean,
    actionsEnabled: Boolean,
    loadDeck: ((DeckId) -> Unit)?,
    onUp: () -> Unit,
    onToggleAll: () -> Unit,
    onDownload: () -> Unit,
    onPlaylist: () -> Unit,
    onQueue: () -> Unit,
) {
    SelectionToolbar(
        selectionState = selectionState,
        selectedCount = selectedCount,
        onToggleAll = onToggleAll,
        leading = {
            if (canGoUp) {
                IconButton(onClick = onUp, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.drive_folder_up),
                    )
                }
            }
            Text(
                folderName,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.widthIn(max = 220.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    ) {
        if (showSelection) {
            Button(
                onClick = onDownload,
                enabled = downloadEnabled,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.download), maxLines = 1) }
            Button(
                onClick = onPlaylist,
                enabled = actionsEnabled,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(if (playlistTarget) R.string.add_selected else R.string.to_playlist),
                    maxLines = 1,
                )
            }
            if (!playlistTarget) {
                TextButton(
                    onClick = onQueue,
                    enabled = actionsEnabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.to_queue), maxLines = 1) }
            }
            if (loadDeck != null) LoadButtons(loadDeck)
        }
    }
}

private fun matches(track: TrackEntity, query: String): Boolean {
    if (query.isBlank()) return true
    return track.title.contains(query, true) || track.artist.contains(query, true) || track.fileName.contains(query, true)
}

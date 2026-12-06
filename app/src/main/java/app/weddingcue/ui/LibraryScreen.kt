package app.weddingcue.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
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
                LibraryArea.DOWNLOADED -> LibraryTab.DOWNLOADED
                else -> LibraryTab.TABLET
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
    var pendingDelete by remember { mutableStateOf<TrackEntity?>(null) }
    var folderToRemove by remember { mutableStateOf<String?>(null) }
    var pickPlaylistFor by remember { mutableStateOf<List<TrackEntity>?>(null) }
    var pendingDuplicates by remember { mutableStateOf<Pair<String, List<TrackEntity>>?>(null) }
    val folders by graph.library.folders().collectAsState(initial = emptyList())
    val scanning by graph.library.scanning.collectAsState()
    val playlists by graph.lists.summaries().collectAsState(initial = emptyList())
    ScreenColumn(onOpenPlayer = onPlayer) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BackTitle(stringResource(R.string.library), onBack)
            if (targetDeck != null) Text(stringResource(R.string.load_on_deck, targetDeck.name))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TabButton(stringResource(R.string.source_tablet), tab == LibraryTab.TABLET) { tab = LibraryTab.TABLET }
                TabButton(stringResource(R.string.source_drive), tab == LibraryTab.DRIVE) { tab = LibraryTab.DRIVE }
                TabButton(stringResource(R.string.source_downloaded), tab == LibraryTab.DOWNLOADED) { tab = LibraryTab.DOWNLOADED }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.search)) },
            )
            when (tab) {
                LibraryTab.TABLET -> TabletPane(
                    folders = folders.map { it.treeUri to it.name },
                    scanning = scanning,
                    query = query,
                    targetDeck = targetDeck,
                    focusTrackId = focused?.takeIf { it.area == LibraryArea.TABLET }?.trackId,
                    onRemove = { folderToRemove = it },
                    onLoad = { track, deck ->
                        graph.engine.rememberLoad(
                            LoadPlace.Library(track.id, LibraryArea.TABLET, track.folderUri, null),
                        )
                        graph.engine.loadTrack(deck, track.id)
                        onLoaded()
                    },
                    onQueue = { scope.launch { graph.lists.addToQueue(it) } },
                    onPlaylist = { pickPlaylistFor = listOf(it) },
                )
                LibraryTab.DRIVE -> DrivePane(
                    query = query,
                    targetDeck = targetDeck,
                    focusFileId = focused?.takeIf { it.area == LibraryArea.DRIVE }?.trackId?.removePrefix("drive:"),
                    onLoad = { id, deck ->
                        val folder = graph.drive.currentFolder()
                        graph.engine.rememberLoad(
                            LoadPlace.Library(id, LibraryArea.DRIVE, folder.first, folder.second),
                        )
                        graph.engine.loadTrack(deck, id)
                        onLoaded()
                    },
                    onQueue = { entries ->
                        scope.launch {
                            entries.forEach { entry ->
                                val track = graph.library.ensureDriveTrack(entry.id, entry.name, entry.sizeBytes, null, entry.downloaded)
                                graph.lists.addToQueue(track)
                            }
                        }
                    },
                    onPlaylist = { entries ->
                        scope.launch {
                            pickPlaylistFor = entries.map { entry ->
                                graph.library.ensureDriveTrack(entry.id, entry.name, entry.sizeBytes, null, entry.downloaded)
                            }
                        }
                    },
                )
                LibraryTab.DOWNLOADED -> DownloadedPane(
                    query = query,
                    targetDeck = targetDeck,
                    focusTrackId = focused?.takeIf { it.area == LibraryArea.DOWNLOADED }?.trackId,
                    onLoad = { track, deck ->
                        graph.engine.rememberLoad(
                            LoadPlace.Library(track.id, LibraryArea.DOWNLOADED, null, null),
                        )
                        graph.engine.loadTrack(deck, track.id)
                        onLoaded()
                    },
                    onQueue = { scope.launch { graph.lists.addToQueue(it) } },
                    onPlaylist = { pickPlaylistFor = listOf(it) },
                    onDelete = { pendingDelete = it },
                )
            }
        }
    }
    pendingDelete?.let { track ->
        ConfirmDialog(
            body = stringResource(R.string.delete_file_body),
            onConfirm = {
                scope.launch { graph.library.deleteDownload(track.id) }
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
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
            playlists = if (playlistId != null) playlists.filter { it.id == playlistId } else playlists,
            onPick = { id ->
                scope.launch {
                    val fresh = ArrayList<TrackEntity>()
                    val duplicates = ArrayList<TrackEntity>()
                    for (track in tracks) {
                        if (graph.lists.containsTrack(id, track.id)) duplicates.add(track) else fresh.add(track)
                    }
                    fresh.forEach { graph.lists.addTrack(id, it) }
                    pickPlaylistFor = null
                    if (duplicates.isNotEmpty()) pendingDuplicates = id to duplicates
                }
            },
            onCreate = { name ->
                scope.launch {
                    val id = graph.lists.create(name)
                    tracks.forEach { graph.lists.addTrack(id, it) }
                }
                pickPlaylistFor = null
            },
            onDismiss = { pickPlaylistFor = null },
        )
    }
    pendingDuplicates?.let { (playlistId, duplicates) ->
        ConfirmDialog(
            body = stringResource(
                if (duplicates.size == 1) R.string.duplicate_track_body else R.string.duplicate_tracks_body,
            ),
            onConfirm = {
                scope.launch { duplicates.forEach { graph.lists.addTrack(playlistId, it) } }
                pendingDuplicates = null
            },
            onDismiss = { pendingDuplicates = null },
        )
    }
}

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
    focusTrackId: String?,
    onRemove: (String) -> Unit,
    onLoad: (TrackEntity, DeckId) -> Unit,
    onQueue: (TrackEntity) -> Unit,
    onPlaylist: (TrackEntity) -> Unit,
) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val folderName = stringResource(R.string.tablet_music)
    var notice by remember { mutableStateOf<String?>(null) }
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
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.tablet_music_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { loadTabletMusic() }) { Text(stringResource(R.string.load_tablet_music)) }
            if (scanning) Text(stringResource(R.string.scanning))
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (folders.isEmpty()) Text(stringResource(R.string.empty_library_tablet))
        folders.forEach { (uri, name) ->
            key(uri) {
                FolderBlock(uri, name, query, targetDeck, focusTrackId, { onRemove(uri) }, onLoad, onQueue, onPlaylist)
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
    onRemove: () -> Unit,
    onLoad: (TrackEntity, DeckId) -> Unit,
    onQueue: (TrackEntity) -> Unit,
    onPlaylist: (TrackEntity) -> Unit,
) {
    val tracks by LocalGraph.current.library.tracksIn(uri).collectAsState(initial = emptyList())
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onRemove) { Text(stringResource(R.string.remove_folder)) }
        }
        tracks.filter { matches(it, query) }.forEach { track ->
            FocusAnchor(focused = track.id == focusTrackId) {
                TrackRow(
                    track = track,
                    targetDeck = targetDeck,
                    showLoad = track.readable,
                    onLoad = onLoad,
                    onQueue = onQueue,
                    onPlaylist = onPlaylist,
                    onDelete = null,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.DownloadedPane(
    query: String,
    targetDeck: DeckId?,
    focusTrackId: String?,
    onLoad: (TrackEntity, DeckId) -> Unit,
    onQueue: (TrackEntity) -> Unit,
    onPlaylist: (TrackEntity) -> Unit,
    onDelete: (TrackEntity) -> Unit,
) {
    val graph = LocalGraph.current
    val tracks by graph.library.downloaded().collectAsState(initial = emptyList())
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.storage_line, formatBytes(graph.library.cacheBytes()), formatBytes(graph.library.freeBytes())))
        tracks.filter { matches(it, query) }.forEach { track ->
            FocusAnchor(focused = track.id == focusTrackId) {
            TrackRow(
                track = track,
                targetDeck = targetDeck,
                showLoad = track.readable && !track.playUri.isNullOrBlank(),
                onLoad = onLoad,
                onQueue = onQueue,
                onPlaylist = onPlaylist,
                onDelete = onDelete,
            )
            }
        }
    }
}

@Composable
private fun ColumnScope.DrivePane(
    query: String,
    targetDeck: DeckId?,
    focusFileId: String?,
    onLoad: (String, DeckId) -> Unit,
    onQueue: (List<DriveEntry>) -> Unit,
    onPlaylist: (List<DriveEntry>) -> Unit,
) {
    val graph = LocalGraph.current
    val drive by graph.drive.state.collectAsState()
    var selected by remember { mutableStateOf(setOf<String>()) }
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        graph.drive.onSignInResult(result.data)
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
    val folders = visible.filter { it.folder }
    val files = visible.filter { !it.folder }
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
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DriveSetupButton()
        if (!drive.online) {
            Text(stringResource(R.string.drive_need_network))
            return@Column
        }
        if (drive.email == null) {
            Button(onClick = { signIn.launch(graph.drive.signInIntent()) }) {
                Text(stringResource(R.string.drive_connect))
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(drive.email ?: "", modifier = Modifier.weight(1f))
            TextButton(onClick = graph.drive::disconnect) { Text(stringResource(R.string.drive_disconnect)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (drive.canGoUp) {
                TextButton(onClick = { leaveFolder(graph.drive::up) }) { Text("↑") }
            }
            Text(
                drive.folderName,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        drive.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (drive.loading) Text(stringResource(R.string.scanning))
        if (files.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TriStateCheckbox(state = selectionState, onClick = { toggleAll() })
                Text(
                    stringResource(R.string.select_all),
                    modifier = Modifier.clickable { toggleAll() },
                )
                Text(
                    stringResource(R.string.selected_count, chosen.size),
                    modifier = Modifier.padding(start = 12.dp).weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { chosen.filter { !it.downloaded }.forEach { graph.drive.download(it) } },
                    enabled = chosen.any { !it.downloaded },
                ) { Text(stringResource(R.string.download)) }
                TextButton(onClick = { onPlaylist(chosen) }, enabled = chosen.isNotEmpty()) {
                    Text(stringResource(R.string.to_playlist))
                }
                TextButton(onClick = { onQueue(chosen) }, enabled = chosen.isNotEmpty()) {
                    Text(stringResource(R.string.to_queue))
                }
                val only = chosen.singleOrNull()
                if (only != null && only.downloaded) {
                    LoadButtons(targetDeck) { onLoad(LibraryRepository.driveId(only.id), it) }
                }
            }
            if (drive.pendingDownloads > 0) {
                Text(
                    stringResource(R.string.download_waiting, drive.pendingDownloads),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            folders.forEach { entry ->
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable {
                        leaveFolder { graph.drive.openFolder(entry.id, entry.name) }
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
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
            files.forEach { entry ->
                FocusAnchor(focused = entry.id == focusFileId) {
                DriveFileRow(
                    entry = entry,
                    checked = entry.id in selected,
                    download = drive.downloads[entry.id],
                    onChecked = { on ->
                        selected = if (on) selected + entry.id else selected - entry.id
                    },
                    onRetry = { graph.drive.download(entry) },
                )
                }
            }
        }
    }
}

@Composable
private fun DriveFileRow(
    entry: DriveEntry,
    checked: Boolean,
    download: app.weddingcue.drive.DownloadState?,
    onChecked: (Boolean) -> Unit,
    onRetry: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onChecked(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChecked)
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.downloaded) {
                Text(
                    stringResource(R.string.source_downloaded),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (download?.error != null) {
                Text(download.error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            } else if (download != null) {
                LinearProgressIndicator(progress = { download.progress }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun TrackRow(
    track: TrackEntity,
    targetDeck: DeckId?,
    showLoad: Boolean,
    onLoad: (TrackEntity, DeckId) -> Unit,
    onQueue: (TrackEntity) -> Unit,
    onPlaylist: (TrackEntity) -> Unit,
    onDelete: ((TrackEntity) -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val meta = listOfNotNull(
            namedArtist(track.artist),
            formatClock(track.durationMs),
            track.bpm?.let { stringResource(R.string.bpm_value, it) },
            if (!track.readable) stringResource(R.string.unreadable) else null,
            if (!showLoad && track.readable) stringResource(R.string.unavailable) else null,
        ).joinToString(" · ")
        Text(meta, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row {
            if (showLoad) LoadButtons(targetDeck) { onLoad(track, it) }
            TextButton(onClick = { onPlaylist(track) }) { Text(stringResource(R.string.to_playlist)) }
            TextButton(onClick = { onQueue(track) }) { Text(stringResource(R.string.to_queue)) }
            if (onDelete != null) TextButton(onClick = { onDelete(track) }) { Text(stringResource(R.string.delete)) }
        }
    }
}

@Composable
private fun TabButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) Button(onClick = onClick) { Text(label) } else OutlinedButton(onClick = onClick) { Text(label) }
}

private fun matches(track: TrackEntity, query: String): Boolean {
    if (query.isBlank()) return true
    return track.title.contains(query, true) || track.artist.contains(query, true) || track.fileName.contains(query, true)
}

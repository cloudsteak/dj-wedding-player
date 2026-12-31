package app.weddingcue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.data.PlaylistSummary
import app.weddingcue.data.ResolvedEntry
import app.weddingcue.data.TrackFileStatus
import app.weddingcue.engine.LoadPlace
import app.weddingcue.model.DeckId
import app.weddingcue.model.PlaylistSort
import kotlinx.coroutines.launch

@Composable
fun PlaylistsScreen(
    targetDeck: DeckId?,
    initialPlaylistId: String?,
    focusEntryId: String?,
    onAddTracks: (String) -> Unit,
    onBack: () -> Unit,
    onPlayer: () -> Unit,
    onLoaded: () -> Unit,
) {
    var openId by remember { mutableStateOf(initialPlaylistId) }
    val openedDirectly = initialPlaylistId != null
    if (openId == null) {
        PlaylistIndex(onOpen = { openId = it }, onBack = onBack, onPlayer = onPlayer)
    } else {
        PlaylistDetail(
            id = openId!!,
            targetDeck = targetDeck,
            focusEntryId = if (openId == initialPlaylistId) focusEntryId else null,
            onAddTracks = { onAddTracks(openId!!) },
            onBack = { if (openedDirectly) onBack() else openId = null },
            onPlayer = onPlayer,
            onLoaded = onLoaded,
        )
    }
}

@Composable
private fun PlaylistIndex(onOpen: (String) -> Unit, onBack: () -> Unit, onPlayer: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val lists by graph.lists.summaries().collectAsState(initial = emptyList())
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deleting by remember { mutableStateOf<PlaylistSummary?>(null) }
    ScreenColumn(onPlayer) {
        Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BackTitle(stringResource(R.string.playlists_title), onBack)
            AnalysisProgress()
            EngineBanner()
            MixControls(queue = false)
            Button(onClick = { creating = true }) { Text(stringResource(R.string.new_playlist)) }
            if (lists.isEmpty()) Text(stringResource(R.string.empty_playlists))
            lists.forEachIndexed { index, playlist ->
                Row(
                    Modifier.fillMaxWidth().background(listRowColor(index)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        playlist.name,
                        modifier = Modifier.weight(1f).clickable { onOpen(playlist.id) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.playlist_meta, playlist.count, formatClock(playlist.totalMs)),
                        modifier = Modifier.padding(end = 8.dp),
                        maxLines = 1,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(
                        onClick = {
                            graph.engine.startPlaylist(playlist.id)
                            onPlayer()
                        },
                        enabled = playlist.count > 0,
                    ) {
                        Text(stringResource(R.string.autoplay), maxLines = 1)
                    }
                    TextButton(
                        onClick = {
                            scope.launch {
                                graph.lists.addPlaylistToQueue(playlist.id)
                                graph.engine.onListsChanged()
                            }
                        },
                        enabled = playlist.count > 0,
                    ) {
                        Text(stringResource(R.string.all_to_queue), maxLines = 1)
                    }
                    TextButton(
                        onClick = {
                            scope.launch { graph.library.reanalyze(graph.lists.trackIds(playlist.id)) }
                        },
                        enabled = playlist.count > 0,
                    ) {
                        Text(stringResource(R.string.reanalyze_playlist), maxLines = 1)
                    }
                    TextButton(onClick = { renaming = playlist }) { Text(stringResource(R.string.rename), maxLines = 1) }
                    TextButton(onClick = { deleting = playlist }) { Text(stringResource(R.string.delete), maxLines = 1) }
                }
            }
        }
    }
    if (creating) {
        NameDialog(
            initial = "",
            onConfirm = {
                scope.launch { graph.lists.create(it) }
                creating = false
            },
            onDismiss = { creating = false },
        )
    }
    renaming?.let { playlist ->
        NameDialog(
            initial = playlist.name,
            onConfirm = {
                scope.launch { graph.lists.rename(playlist.id, it) }
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { playlist ->
        ConfirmDialog(
            body = stringResource(R.string.delete_playlist_body),
            onConfirm = {
                scope.launch { graph.lists.delete(playlist.id) }
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun PlaylistDetail(
    id: String,
    targetDeck: DeckId?,
    focusEntryId: String?,
    onAddTracks: () -> Unit,
    onBack: () -> Unit,
    onPlayer: () -> Unit,
    onLoaded: () -> Unit,
) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val entries by graph.lists.entries(id).collectAsState(initial = emptyList())
    val summaries by graph.lists.summaries().collectAsState(initial = emptyList())
    val name = summaries.firstOrNull { it.id == id }?.name ?: ""
    val playable = entries.any { it.available }
    // Default view = drag-editable working order. Date added is a separate sort.
    var sortMode by remember(id) { mutableStateOf(PlaylistSort.DEFAULT) }
    var shuffled by remember(id) { mutableStateOf(false) }
    fun applySort(sort: PlaylistSort) {
        scope.launch {
            graph.lists.sortPlaylist(id, sort)
            graph.engine.onListsChanged()
            sortMode = sort
            shuffled = false
        }
    }
    fun applyShuffle() {
        scope.launch {
            graph.lists.shufflePlaylist(id)
            graph.engine.onListsChanged()
            shuffled = true
        }
    }
    fun applyReset() {
        scope.launch {
            graph.lists.resetPlaylistOrder(id)
            graph.engine.onListsChanged()
            sortMode = PlaylistSort.DEFAULT
            shuffled = false
        }
    }
    val canDrag = sortMode == PlaylistSort.DEFAULT && !shuffled
    ScreenColumn(onPlayer) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            MixControls(queue = false)
            Row {
                Button(
                    onClick = {
                        graph.engine.startPlaylist(id)
                        onPlayer()
                    },
                    enabled = playable,
                ) {
                    Text(stringResource(R.string.autoplay))
                }
                TextButton(onClick = onAddTracks) { Text(stringResource(R.string.add_tracks)) }
                TextButton(
                    onClick = { scope.launch { graph.library.reanalyze(graph.lists.trackIds(id)) } },
                    enabled = entries.isNotEmpty(),
                ) {
                    Text(stringResource(R.string.reanalyze_playlist))
                }
                TextButton(
                    onClick = {
                        scope.launch {
                            graph.lists.addPlaylistToQueue(id)
                            graph.engine.onListsChanged()
                        }
                    },
                    enabled = entries.isNotEmpty(),
                ) {
                    Text(stringResource(R.string.all_to_queue))
                }
            }
            AnalysisProgress()
            EngineBanner()
            if (entries.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlaylistSortChip(
                        label = stringResource(R.string.playlist_sort_default),
                        selected = sortMode == PlaylistSort.DEFAULT && !shuffled,
                        onClick = { applySort(PlaylistSort.DEFAULT) },
                    )
                    PlaylistSortChip(
                        label = stringResource(R.string.playlist_sort_date_added),
                        selected = sortMode == PlaylistSort.DATE_ADDED && !shuffled,
                        onClick = { applySort(PlaylistSort.DATE_ADDED) },
                    )
                    PlaylistSortChip(
                        label = stringResource(R.string.playlist_sort_bpm),
                        selected = sortMode == PlaylistSort.BPM && !shuffled,
                        onClick = { applySort(PlaylistSort.BPM) },
                    )
                    PlaylistSortChip(
                        label = stringResource(R.string.playlist_sort_key),
                        selected = sortMode == PlaylistSort.KEY && !shuffled,
                        onClick = { applySort(PlaylistSort.KEY) },
                    )
                    PlaylistSortChip(
                        label = stringResource(R.string.playlist_sort_duration),
                        selected = sortMode == PlaylistSort.DURATION && !shuffled,
                        onClick = { applySort(PlaylistSort.DURATION) },
                    )
                    PlaylistSortChip(
                        label = stringResource(R.string.playlist_sort_random),
                        selected = shuffled,
                        onClick = { applyShuffle() },
                    )
                    TextButton(
                        onClick = { applyReset() },
                        enabled = sortMode != PlaylistSort.DEFAULT || shuffled,
                    ) {
                        Text(stringResource(R.string.playlist_sort_reset))
                    }
                }
            }
            if (entries.isEmpty()) {
                Text(stringResource(R.string.empty_playlist))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                entries.forEachIndexed { index, entry ->
                    key(entry.entryId) {
                    val focused = entry.entryId == focusEntryId
                    FocusAnchor(focused = focused, highlight = false) {
                        EntryRow(
                            entry = entry,
                            index = index,
                            last = entries.lastIndex,
                            focused = focused,
                            reorderable = canDrag,
                            onMove = { from, to ->
                                scope.launch {
                                    graph.lists.moveEntry(id, from, to, editDefault = canDrag)
                                    graph.engine.onListsChanged()
                                }
                            },
                            onRemove = {
                                scope.launch {
                                    graph.lists.removeEntry(entry.entryId)
                                    graph.engine.onListsChanged()
                                }
                            },
                            onReanalyze = if (entry.available) {
                                { graph.library.requestAnalysis(entry.trackId) }
                            } else {
                                null
                            },
                        ) {
                            if (entry.available) {
                                val damagedText = stringResource(R.string.file_damaged)
                                LoadButtons { deck ->
                                    if (TrackFileStatus.normalize(entry.fileStatus) == TrackFileStatus.DAMAGED) {
                                        graph.engine.showBanner(damagedText)
                                    } else {
                                        graph.engine.rememberLoad(LoadPlace.Playlist(id, entry.entryId))
                                        graph.engine.loadTrack(deck, entry.trackId)
                                        if (TrackFileStatus.normalize(entry.fileStatus) == TrackFileStatus.OK) onLoaded()
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistSortChip(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick) { Text(label, maxLines = 1) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label, maxLines = 1) }
    }
}

@Composable
fun MixControls(queue: Boolean) {
    val engine = LocalGraph.current.engine
    val ui by engine.ui.collectAsState()
    val enabled = if (queue) ui.queueAutoMix else ui.playlistAutoMix
    val seconds = if (queue) ui.queueOverlap else ui.playlistOverlap
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.auto_mix))
        Switch(
            checked = enabled,
            onCheckedChange = { if (queue) engine.setQueueAutoMix(it) else engine.setPlaylistAutoMix(it) },
        )
        Text(stringResource(R.string.overlap))
        TextButton(onClick = {
            val next = (seconds - 1).coerceAtLeast(0)
            if (queue) engine.setQueueOverlap(next) else engine.setPlaylistOverlap(next)
        }, enabled = seconds > 0) { Text("−") }
        Text(stringResource(R.string.overlap_seconds, seconds))
        TextButton(onClick = {
            val next = (seconds + 1).coerceAtMost(30)
            if (queue) engine.setQueueOverlap(next) else engine.setPlaylistOverlap(next)
        }, enabled = seconds < 30) { Text("+") }
    }
}

@Composable
fun EntryRow(
    entry: ResolvedEntry,
    index: Int,
    last: Int,
    onMove: (Int, Int) -> Unit,
    onRemove: () -> Unit,
    focused: Boolean = false,
    reorderable: Boolean = true,
    onReanalyze: (() -> Unit)? = null,
    removeBody: String = stringResource(R.string.remove_track_body),
    actions: @Composable RowScope.() -> Unit = {},
) {
    var dragY by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableFloatStateOf(1f) }
    var confirmRemove by remember { mutableStateOf(false) }
    val settings by LocalGraph.current.settings.state.collectAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { rowHeight = it.height.toFloat().coerceAtLeast(1f) }
            .zIndex(if (dragY != 0f) 1f else 0f)
            .offset { IntOffset(0, dragY.roundToInt()) }
            .background(listRowColor(index, focused)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (reorderable) {
            DragHandle(
                onDelta = { dragY += it },
                onEnd = {
                    val steps = (dragY / rowHeight).roundToInt()
                    dragY = 0f
                    if (steps != 0) onMove(index, (index + steps).coerceIn(0, last))
                },
            )
        }
        Text(
            entry.title,
            modifier = Modifier.weight(1.4f).padding(end = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        entry.musicalKey?.let { keyName ->
            Text(settings.keyNotation.format(keyName), modifier = Modifier.padding(end = 8.dp), maxLines = 1)
        }
        entry.bpm?.let { bpm ->
            Text(
                stringResource(R.string.bpm_value, bpm),
                modifier = Modifier.padding(end = 8.dp),
                maxLines = 1,
            )
        }
        namedArtist(entry.artist)?.let { artist ->
            Text(
                artist,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(formatClock(entry.durationMs), modifier = Modifier.padding(end = 8.dp), maxLines = 1)
        when {
            TrackFileStatus.normalize(entry.fileStatus) == TrackFileStatus.DAMAGED -> Text(
                stringResource(R.string.file_damaged),
                modifier = Modifier.padding(end = 8.dp),
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            !entry.available -> Text(
                stringResource(R.string.unavailable),
                modifier = Modifier.padding(end = 8.dp),
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        actions()
        if (onReanalyze != null) {
            IconButton(onClick = onReanalyze) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reanalyze_track))
            }
        }
        IconButton(onClick = { confirmRemove = true }) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = stringResource(R.string.remove),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
    if (confirmRemove) {
        ConfirmDialog(
            body = removeBody,
            onConfirm = {
                confirmRemove = false
                onRemove()
            },
            onDismiss = { confirmRemove = false },
        )
    }
}

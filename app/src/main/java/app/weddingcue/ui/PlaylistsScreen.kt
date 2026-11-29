package app.weddingcue.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.data.PlaylistSummary
import app.weddingcue.data.ResolvedEntry
import kotlinx.coroutines.launch

@Composable
fun PlaylistsScreen(onAddTracks: (String) -> Unit, onBack: () -> Unit) {
    var openId by remember { mutableStateOf<String?>(null) }
    if (openId == null) {
        PlaylistIndex(onOpen = { openId = it }, onBack = onBack)
    } else {
        PlaylistDetail(openId!!, onAddTracks = { onAddTracks(openId!!) }, onBack = { openId = null }, onLeave = onBack)
    }
}

@Composable
private fun PlaylistIndex(onOpen: (String) -> Unit, onBack: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val lists by graph.lists.summaries().collectAsState(initial = emptyList())
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deleting by remember { mutableStateOf<PlaylistSummary?>(null) }
    ScreenColumn(onBack) {
        Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.playlists_title), style = MaterialTheme.typography.headlineSmall)
            MixControls(queue = false)
            Button(onClick = { creating = true }) { Text(stringResource(R.string.new_playlist)) }
            if (lists.isEmpty()) Text(stringResource(R.string.empty_playlists))
            lists.forEach { playlist ->
                Column(Modifier.fillMaxWidth()) {
                    TextButton(onClick = { onOpen(playlist.id) }) {
                        Text(playlist.name, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(stringResource(R.string.playlist_meta, playlist.count, formatClock(playlist.totalMs)))
                    Row {
                        TextButton(onClick = { graph.engine.startPlaylist(playlist.id) }, enabled = playlist.count > 0) {
                            Text(stringResource(R.string.autoplay))
                        }
                        TextButton(onClick = { scope.launch { graph.lists.addPlaylistToQueue(playlist.id) } }, enabled = playlist.count > 0) {
                            Text(stringResource(R.string.all_to_queue))
                        }
                        TextButton(onClick = { renaming = playlist }) { Text(stringResource(R.string.rename)) }
                        TextButton(onClick = { deleting = playlist }) { Text(stringResource(R.string.delete)) }
                    }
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
private fun PlaylistDetail(id: String, onAddTracks: () -> Unit, onBack: () -> Unit, onLeave: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val entries by graph.lists.entries(id).collectAsState(initial = emptyList())
    val summaries by graph.lists.summaries().collectAsState(initial = emptyList())
    val name = summaries.firstOrNull { it.id == id }?.name ?: ""
    val playable = entries.any { it.available }
    ScreenColumn(onLeave) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("←") }
                Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            MixControls(queue = false)
            Row {
                Button(onClick = { graph.engine.startPlaylist(id) }, enabled = playable) {
                    Text(stringResource(R.string.autoplay))
                }
                TextButton(onClick = onAddTracks) { Text(stringResource(R.string.add_tracks)) }
                TextButton(onClick = { scope.launch { graph.lists.addPlaylistToQueue(id) } }, enabled = entries.isNotEmpty()) {
                    Text(stringResource(R.string.all_to_queue))
                }
            }
            if (entries.isEmpty()) {
                Text(stringResource(R.string.empty_playlist))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                entries.forEachIndexed { index, entry ->
                    EntryRow(entry, index, entries.lastIndex, { from, to -> scope.launch { graph.lists.moveEntry(id, from, to) } }) {
                        scope.launch { graph.lists.removeEntry(entry.entryId) }
                    }
                }
            }
        }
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
fun EntryRow(entry: ResolvedEntry, index: Int, last: Int, onMove: (Int, Int) -> Unit, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        DragHandle(index, last, onMove)
        Column(Modifier.weight(1f)) {
            Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                entry.artist.takeIf { it.isNotBlank() },
                formatClock(entry.durationMs),
                if (!entry.available) stringResource(R.string.unavailable) else null,
            ).joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onRemove) { Text(stringResource(R.string.remove)) }
    }
}

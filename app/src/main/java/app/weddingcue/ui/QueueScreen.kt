package app.weddingcue.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.data.TrackFileStatus
import app.weddingcue.engine.LoadPlace
import app.weddingcue.model.DeckId
import kotlinx.coroutines.launch

@Composable
fun QueueScreen(
    targetDeck: DeckId?,
    focusEntryId: String?,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    onPlayer: () -> Unit,
    onLoaded: () -> Unit,
) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val entries by graph.lists.queue().collectAsState(initial = emptyList())
    var clearing by remember { mutableStateOf(false) }
    val playable = entries.any { it.available }
    ScreenColumn(onPlayer) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            BackTitle(stringResource(R.string.mode_queue), onBack)
            AnalysisProgress()
            EngineBanner()
            MixControls(queue = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        graph.engine.startQueue()
                        onPlayer()
                    },
                    enabled = playable,
                ) {
                    Text(stringResource(R.string.autoplay))
                }
                TextButton(onClick = onAdd) { Text(stringResource(R.string.add_tracks)) }
                TextButton(onClick = { clearing = true }, enabled = entries.isNotEmpty()) {
                    Text(stringResource(R.string.clear_queue))
                }
            }
            if (entries.isEmpty()) {
                Text(stringResource(R.string.empty_queue))
            } else {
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
                                onMove = { from, to ->
                                    scope.launch {
                                        graph.lists.moveQueue(from, to)
                                        graph.engine.onListsChanged()
                                    }
                                },
                                onRemove = {
                                    scope.launch {
                                        graph.lists.removeQueue(entry.entryId)
                                        graph.engine.onListsChanged()
                                    }
                                },
                            ) {
                                if (entry.available) {
                                    val damagedText = stringResource(R.string.file_damaged)
                                    LoadButtons { deck ->
                                        if (TrackFileStatus.normalize(entry.fileStatus) == TrackFileStatus.DAMAGED) {
                                            graph.engine.showBanner(damagedText)
                                        } else {
                                            graph.engine.rememberLoad(LoadPlace.Queue(entry.entryId))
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
    if (clearing) {
        ConfirmDialog(
            body = stringResource(R.string.clear_queue_body),
            onConfirm = {
                scope.launch {
                    graph.lists.clearQueue()
                    graph.engine.onListsChanged()
                }
                clearing = false
            },
            onDismiss = { clearing = false },
        )
    }
}

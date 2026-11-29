package app.weddingcue.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.engine.DeckUi
import app.weddingcue.model.Waveform

@Composable
fun DriveSetupButton() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.drive_setup_button)) }
    if (!open) return
    Dialog(onDismissRequest = { open = false }) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.drive_setup_title), style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.drive_setup_intro))
                    Text(stringResource(R.string.drive_setup_steps), modifier = Modifier.padding(top = 12.dp))
                }
                TextButton(onClick = { open = false }, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.drive_setup_close))
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(body: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun NameDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { androidx.compose.runtime.mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.playlist_name_hint)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun NowBar(onOpen: () -> Unit) {
    val engine = LocalGraph.current.engine
    val ui by engine.ui.collectAsState()
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DeckSummary("A", ui.deckA, Modifier.weight(1f))
            DeckSummary("B", ui.deckB, Modifier.weight(1f))
        }
    }
}

@Composable
private fun DeckSummary(label: String, deck: DeckUi, modifier: Modifier) {
    val title = if (deck.empty) stringResource(R.string.no_track) else deck.title
    val state = if (deck.playing || deck.pendingStart) {
        stringResource(R.string.playing_short)
    } else {
        stringResource(R.string.stopped_short)
    }
    Text(
        text = "$label · $title · $state",
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
fun VerticalFader(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val callback = rememberUpdatedState(onChange)
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(
        modifier.pointerInput(Unit) {
            detectTapGestures { offset ->
                val height = size.height.coerceAtLeast(1).toFloat()
                callback.value(1f - (offset.y / height).coerceIn(0f, 1f))
            }
        }.pointerInput(Unit) {
            detectVerticalDragGestures { change, _ ->
                val height = size.height.coerceAtLeast(1).toFloat()
                callback.value(1f - (change.position.y / height).coerceIn(0f, 1f))
            }
        },
    ) {
        val width = 8.dp.toPx()
        val left = (size.width - width) / 2f
        drawRoundRect(track, Offset(left, 0f), Size(width, size.height), cornerRadius = CornerRadius(4.dp.toPx()))
        val top = (1f - value.coerceIn(0f, 1f)) * size.height
        drawRoundRect(primary, Offset(left, top), Size(width, size.height - top), cornerRadius = CornerRadius(4.dp.toPx()))
        drawCircle(primary, radius = 11.dp.toPx(), center = Offset(size.width / 2f, top.coerceIn(11.dp.toPx(), size.height - 11.dp.toPx())))
    }
}

@Composable
fun LevelMeter(level: Float, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.width(8.dp).fillMaxHeight()) {
        drawRoundRect(track, cornerRadius = CornerRadius(3.dp.toPx()))
        val amount = level.coerceIn(0f, 1f)
        val top = size.height * (1f - amount)
        drawRoundRect(
            color,
            topLeft = Offset(0f, top),
            size = Size(size.width, size.height - top),
            cornerRadius = CornerRadius(3.dp.toPx()),
        )
    }
}

@Composable
fun WaveformView(
    waveform: Waveform?,
    positionMs: Long,
    durationMs: Long,
    cues: List<Long?>,
    firstBeatMs: Long?,
    bpm: Float?,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val callback = rememberUpdatedState(onSeek)
    val primary = MaterialTheme.colorScheme.primary
    val wave = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    val beat = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).pointerInput(durationMs) {
            detectTapGestures { offset ->
                if (size.width > 0) callback.value(offset.x / size.width)
            }
        }.pointerInput(durationMs) {
            detectDragGestures { change, _ ->
                if (size.width > 0) callback.value((change.position.x / size.width).coerceIn(0f, 1f))
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val mid = size.height / 2f
            if (waveform == null || waveform.peaks.isEmpty() || durationMs <= 0L) {
                drawLine(wave, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 2f)
            } else {
                val peaks = waveform.peaks
                val step = size.width / peaks.size
                for (index in peaks.indices) {
                    val amp = (peaks[index].toInt() and 0xFF) / 255f
                    val h = amp * (size.height * 0.46f)
                    drawRect(wave, Offset(index * step, mid - h), Size(step.coerceAtLeast(1f), h * 2f))
                }
                if (bpm != null && bpm > 0f && firstBeatMs != null) {
                    val period = 60_000f / bpm
                    var beatAt = firstBeatMs.toFloat()
                    var drawn = 0
                    while (beatAt < durationMs && drawn < 800) {
                        val x = (beatAt / durationMs) * size.width
                        drawLine(beat, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        beatAt += period
                        drawn++
                    }
                }
                cues.forEachIndexed { index, cue ->
                    if (cue != null) {
                        val x = (cue.toFloat() / durationMs) * size.width
                        drawLine(CueColors[index], Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
                    }
                }
                val playhead = (positionMs.toFloat() / durationMs) * size.width
                drawLine(primary, Offset(playhead, 0f), Offset(playhead, size.height), strokeWidth = 3f)
            }
        }
    }
}

@Composable
fun CuePads(cues: List<Long?>, enabled: Boolean, onCue: (Int) -> Unit, onDelete: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        for (slot in 0 until 8) {
            val position = cues.getOrNull(slot)
            val color = if (position == null) MaterialTheme.colorScheme.surfaceVariant else CueColors[slot]
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(color)
                    .pointerInput(slot, enabled, position) {
                        detectTapGestures(
                            onTap = { if (enabled) onCue(slot) },
                            onLongPress = { if (enabled && position != null) onDelete(slot) },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${slot + 1}",
                    color = if (position == null) MaterialTheme.colorScheme.onSurface else Color(0xFF1A1A1A),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
fun DragHandle(index: Int, lastIndex: Int, onMove: (Int, Int) -> Unit) {
    val indexState = rememberUpdatedState(index)
    val lastState = rememberUpdatedState(lastIndex)
    val moveState = rememberUpdatedState(onMove)
    var accum by remember { mutableFloatStateOf(0f) }
    Text(
        text = "↕",
        modifier = Modifier
            .size(40.dp)
            .pointerInput(Unit) {
                val threshold = 48.dp.toPx()
                detectVerticalDragGestures(
                    onDragEnd = { accum = 0f },
                    onDragCancel = { accum = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        accum += dragAmount
                        val from = indexState.value
                        if (accum > threshold && from < lastState.value) {
                            moveState.value(from, from + 1)
                            accum -= threshold
                        } else if (accum < -threshold && from > 0) {
                            moveState.value(from, from - 1)
                            accum += threshold
                        }
                    },
                )
            },
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
fun ScreenColumn(onOpenPlayer: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        NowBar(onOpenPlayer)
    }
}

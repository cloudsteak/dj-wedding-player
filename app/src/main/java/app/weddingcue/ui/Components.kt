package app.weddingcue.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.engine.DeckUi
import app.weddingcue.model.Waveform
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
        val gripHalf = 2.dp.toPx()
        val y = top.coerceIn(gripHalf, size.height - gripHalf)
        val gripWidth = 22.dp.toPx()
        drawLine(
            color = primary,
            start = Offset(size.width / 2f - gripWidth / 2f, y),
            end = Offset(size.width / 2f + gripWidth / 2f, y),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun RotaryKnob(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onReset: (() -> Unit)? = null,
) {
    val callback = rememberUpdatedState(onChange)
    val latest = rememberUpdatedState(value)
    val reset = rememberUpdatedState(onReset)
    val rangeStart = valueRange.start
    val rangeEnd = valueRange.endInclusive
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val face = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier.pointerInput(rangeStart, rangeEnd, onReset != null) {
            val travel = 130.dp.toPx().coerceAtLeast(1f)
            val span = (rangeEnd - rangeStart).coerceAtLeast(0.0001f)
            if (onReset == null) {
                var writing = latest.value
                detectVerticalDragGestures(
                    onDragStart = { writing = latest.value },
                    onVerticalDrag = { _, dragAmount ->
                        writing = (writing - dragAmount / travel * span).coerceIn(rangeStart, rangeEnd)
                        callback.value(writing)
                    },
                )
            } else {
                var lastTap = 0L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startY = down.position.y
                    var writing = latest.value
                    var dragged = false
                    var previous = down
                    while (true) {
                        val event = awaitPointerEvent()
                        val next = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (next.changedToUp()) {
                            if (!dragged) {
                                val now = next.uptimeMillis
                                if (now - lastTap <= viewConfiguration.doubleTapTimeoutMillis) {
                                    reset.value?.invoke()
                                    lastTap = 0L
                                } else {
                                    lastTap = now
                                }
                            } else {
                                lastTap = 0L
                            }
                            break
                        }
                        if (!dragged && kotlin.math.abs(next.position.y - startY) > viewConfiguration.touchSlop) {
                            dragged = true
                        }
                        if (dragged) {
                            next.consume()
                            val dragAmount = next.position.y - previous.position.y
                            writing = (writing - dragAmount / travel * span).coerceIn(rangeStart, rangeEnd)
                            callback.value(writing)
                        }
                        previous = next
                    }
                }
            }
        },
    ) {
        val span = (rangeEnd - rangeStart).coerceAtLeast(0.0001f)
        val fraction = ((value.coerceIn(rangeStart, rangeEnd) - rangeStart) / span).coerceIn(0f, 1f)
        val start = 140f
        val sweep = 260f
        val stroke = 3.5.dp.toPx()
        val inset = stroke + 1.dp.toPx()
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        val arcTop = Offset(inset, inset)
        drawArc(
            color = track,
            startAngle = start,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = arcTop,
            size = arcSize,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
        val bipolar = rangeStart < 0f && rangeEnd > 0f
        val activeSweep = if (bipolar) {
            val zero = ((0f - rangeStart) / span).coerceIn(0f, 1f)
            sweep * (fraction - zero)
        } else {
            sweep * fraction
        }
        val activeStart = if (bipolar) {
            val zero = ((0f - rangeStart) / span).coerceIn(0f, 1f)
            if (activeSweep >= 0f) start + sweep * zero else start + sweep * fraction
        } else {
            start
        }
        if (kotlin.math.abs(activeSweep) > 0.4f) {
            drawArc(
                color = primary,
                startAngle = activeStart,
                sweepAngle = kotlin.math.abs(activeSweep),
                useCenter = false,
                topLeft = arcTop,
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        val radius = size.minDimension / 2f - 11.dp.toPx()
        drawCircle(face, radius = radius, center = center)
        drawCircle(ink.copy(alpha = 0.2f), radius = radius, center = center, style = Stroke(1.dp.toPx()))
        val pointer = (start + sweep * fraction) * (PI.toFloat() / 180f)
        val gripStart = radius * 0.22f
        val gripEnd = radius * 0.92f
        drawLine(
            color = primary,
            start = Offset(center.x + cos(pointer) * gripStart, center.y + sin(pointer) * gripStart),
            end = Offset(center.x + cos(pointer) * gripEnd, center.y + sin(pointer) * gripEnd),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun LevelMeter(level: Float, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val amount = level.coerceIn(0f, 1f)
    Canvas(modifier) {
        val segments = 16
        val gap = 1.5.dp.toPx()
        val segH = ((size.height - gap * (segments - 1)) / segments).coerceAtLeast(1f)
        for (index in 0 until segments) {
            val start = index.toFloat() / segments
            val y = size.height - (index + 1) * segH - index * gap
            val lit = amount > start
            val color = if (!lit) {
                track
            } else if (start >= 0.9f) {
                Color(0xFFE35D5D)
            } else if (start >= 0.72f) {
                Color(0xFFE6C15A)
            } else {
                Color(0xFF3DDC84)
            }
            drawRoundRect(color, Offset(0f, y), Size(size.width, segH), CornerRadius(1.dp.toPx()))
        }
    }
}

@Composable
fun StereoMeter(level: Float, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        MeterLane("L", level, Modifier.fillMaxHeight())
        MeterLane("R", level, Modifier.fillMaxHeight())
    }
}

@Composable
private fun MeterLane(label: String, level: Float, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        LevelMeter(level, Modifier.width(8.dp).weight(1f))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackButton(onBack: () -> Unit) {
    val tooltip = stringResource(R.string.back)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tooltip)
        }
    }
}

@Composable
fun BackTitle(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BackButton(onBack)
        Text(title, style = MaterialTheme.typography.headlineSmall)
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
    vertical: Boolean = false,
) {
    val callback = rememberUpdatedState(onSeek)
    val primary = MaterialTheme.colorScheme.primary
    val wave = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    val beat = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    fun fraction(offset: androidx.compose.ui.geometry.Offset, width: Float, height: Float): Float {
        return if (vertical) {
            if (height <= 0f) 0f else (1f - offset.y / height).coerceIn(0f, 1f)
        } else if (width <= 0f) {
            0f
        } else {
            (offset.x / width).coerceIn(0f, 1f)
        }
    }
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).pointerInput(durationMs, vertical) {
            detectTapGestures { offset ->
                callback.value(fraction(offset, size.width.toFloat(), size.height.toFloat()))
            }
        }.pointerInput(durationMs, vertical) {
            detectDragGestures { change, _ ->
                callback.value(fraction(change.position, size.width.toFloat(), size.height.toFloat()))
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val along = if (vertical) size.height else size.width
            val across = if (vertical) size.width else size.height
            val mid = across / 2f
            if (waveform == null || waveform.peaks.isEmpty() || durationMs <= 0L) {
                if (vertical) {
                    drawLine(wave, Offset(mid, 0f), Offset(mid, size.height), strokeWidth = 2f)
                } else {
                    drawLine(wave, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 2f)
                }
            } else {
                val peaks = waveform.peaks
                val step = along / peaks.size
                for (index in peaks.indices) {
                    val amp = (peaks[index].toInt() and 0xFF) / 255f
                    val thickness = amp * (across * 0.46f)
                    if (vertical) {
                        val y = size.height - (index + 1) * step
                        drawRect(wave, Offset(mid - thickness, y), Size(thickness * 2f, step.coerceAtLeast(1f)))
                    } else {
                        drawRect(wave, Offset(index * step, mid - thickness), Size(step.coerceAtLeast(1f), thickness * 2f))
                    }
                }
                if (bpm != null && bpm > 0f && firstBeatMs != null) {
                    val period = 60_000f / bpm
                    var beatAt = firstBeatMs.toFloat()
                    var drawn = 0
                    while (beatAt < durationMs && drawn < 800) {
                        val at = beatAt / durationMs
                        if (vertical) {
                            val y = size.height * (1f - at)
                            drawLine(beat, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        } else {
                            val x = at * size.width
                            drawLine(beat, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        }
                        beatAt += period
                        drawn++
                    }
                }
                cues.forEachIndexed { index, cue ->
                    if (cue != null) {
                        val at = cue.toFloat() / durationMs
                        if (vertical) {
                            val y = size.height * (1f - at)
                            drawLine(CueColors[index], Offset(0f, y), Offset(size.width, y), strokeWidth = 3f)
                        } else {
                            val x = at * size.width
                            drawLine(CueColors[index], Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
                        }
                    }
                }
                val at = positionMs.toFloat() / durationMs
                if (vertical) {
                    val y = size.height * (1f - at)
                    drawLine(primary, Offset(0f, y), Offset(size.width, y), strokeWidth = 3f)
                } else {
                    val x = at * size.width
                    drawLine(primary, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
                }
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

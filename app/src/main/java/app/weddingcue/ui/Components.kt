package app.weddingcue.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.engine.CuePoints
import app.weddingcue.engine.DeckUi
import app.weddingcue.engine.PositionAnchor
import app.weddingcue.engine.MixMath
import app.weddingcue.engine.WaveformAnalysis
import app.weddingcue.model.DeckId
import app.weddingcue.model.Waveform
import app.weddingcue.model.PlayheadPlace
import app.weddingcue.model.WaveformStyle
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

@Composable
fun DriveSetupButton() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.drive_setup_button)) }
    if (open) DriveSetupDialog(onDismiss = { open = false })
}

@Composable
fun DriveSetupDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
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
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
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
    val emergency = if (deck.sourceLost) " · ${stringResource(R.string.emergency_loop_short)}" else ""
    Text(
        text = "$label · $title · $state$emergency",
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
fun Crossfader(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val callback = rememberUpdatedState(onChange)
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val mark = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier
            .height(40.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val width = size.width.coerceAtLeast(1).toFloat()
                    callback.value((offset.x / width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    val width = size.width.coerceAtLeast(1).toFloat()
                    callback.value((change.position.x / width).coerceIn(0f, 1f))
                }
            },
    ) {
        val railHeight = 8.dp.toPx()
        val railTop = (size.height - railHeight) / 2f
        drawRoundRect(
            color = track,
            topLeft = Offset(0f, railTop),
            size = Size(size.width, railHeight),
            cornerRadius = CornerRadius(4.dp.toPx()),
        )
        val centerX = size.width / 2f
        val tickPad = 2.dp.toPx()
        drawLine(
            color = mark,
            start = Offset(centerX, tickPad),
            end = Offset(centerX, size.height - tickPad),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        val gripWidth = 6.dp.toPx()
        val gripHeight = 24.dp.toPx()
        val x = value.coerceIn(0f, 1f) * size.width
        val left = (x - gripWidth / 2f).coerceIn(0f, size.width - gripWidth)
        val gripTop = (size.height - gripHeight) / 2f
        drawRoundRect(
            color = primary,
            topLeft = Offset(left, gripTop),
            size = Size(gripWidth, gripHeight),
            cornerRadius = CornerRadius(3.dp.toPx()),
        )
    }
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
    accent: Color? = null,
    faceColor: Color? = null,
) {
    val callback = rememberUpdatedState(onChange)
    val latest = rememberUpdatedState(value)
    val reset = rememberUpdatedState(onReset)
    val rangeStart = valueRange.start
    val rangeEnd = valueRange.endInclusive
    val primary = accent ?: MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val face = faceColor ?: MaterialTheme.colorScheme.surfaceVariant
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
                    var writing = latest.value
                    val dragged = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                        change.consume()
                        writing = (writing - over / travel * span).coerceIn(rangeStart, rangeEnd)
                        callback.value(writing)
                    }
                    if (dragged == null) {
                        val now = down.uptimeMillis
                        if (now - lastTap <= viewConfiguration.doubleTapTimeoutMillis) {
                            reset.value?.invoke()
                            lastTap = 0L
                        } else {
                            lastTap = now
                        }
                    } else {
                        lastTap = 0L
                        verticalDrag(dragged.id) { change ->
                            val dragAmount = change.position.y - change.previousPosition.y
                            writing = (writing - dragAmount / travel * span).coerceIn(rangeStart, rangeEnd)
                            callback.value(writing)
                            change.consume()
                        }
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

private val MeterGreen = Color(0xFF3DDC84)
private val MeterYellow = Color(0xFFE6C15A)
private val MeterRed = Color(0xFFE35D5D)

@Composable
fun LevelMeter(level: Float, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val amount = level.coerceIn(0f, 1f)
    Canvas(modifier) {
        val segments = 16
        val gap = 1.5.dp.toPx()
        val segH = ((size.height - gap * (segments - 1)) / segments).coerceAtLeast(1f)
        val spanDb = 0f - MixMath.METER_FLOOR_DB
        for (index in 0 until segments) {
            val start = index.toFloat() / segments
            val y = size.height - (index + 1) * segH - index * gap
            val lit = amount > start
            val db = MixMath.METER_FLOOR_DB + start * spanDb
            val color = if (!lit) {
                track
            } else if (db >= -3f) {
                MeterRed
            } else if (db >= -9f) {
                MeterYellow
            } else {
                MeterGreen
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
fun AnalysisProgress() {
    val count by LocalGraph.current.library.analyzing.collectAsState()
    if (count <= 0) return
    Text(
        pluralStringResource(R.plurals.analyzing_tracks, count, count),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
fun EngineBanner() {
    val graph = LocalGraph.current
    val ui by graph.engine.ui.collectAsState()
    val banner = ui.banner ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(banner, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { graph.engine.dismissBanner() }) {
            Text(stringResource(R.string.confirm))
        }
    }
}

@Composable
fun GridUpdateWarning() {
    val library = LocalGraph.current.library
    val needed by library.gridUpdateNeeded.collectAsState()
    val running by library.gridUpdateRunning.collectAsState()
    val remaining by library.analyzing.collectAsState()
    if (!needed) return
    val scope = rememberCoroutineScope()
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when {
                    running && remaining > 0 -> stringResource(R.string.grid_update_running, remaining)
                    running -> stringResource(R.string.grid_update_starting)
                    else -> stringResource(R.string.grid_update_needed)
                },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!running) {
                Button(onClick = { scope.launch { library.reanalyzeLibrary() } }) {
                    Text(stringResource(R.string.grid_update_action))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusAnchor(focused: Boolean, highlight: Boolean = true, content: @Composable () -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(focused) {
        if (focused) requester.bringIntoView()
    }
    val mark = if (focused && highlight) {
        Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
    } else {
        Modifier
    }
    Box(Modifier.fillMaxWidth().then(mark).bringIntoViewRequester(requester)) {
        content()
    }
}

@Composable
fun listRowColor(index: Int, focused: Boolean = false): Color {
    if (focused) return MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    if (index % 2 == 1) return MaterialTheme.colorScheme.surfaceVariant
    return Color.Transparent
}

@Composable
fun LoadButtons(onLoad: (DeckId) -> Unit) {
    val graph = LocalGraph.current
    val settings by graph.settings.state.collectAsState()
    val ui by graph.engine.ui.collectAsState()
    val lock = settings.ejectLock
    DeckLoadButton(
        DeckId.A,
        settings.deckColorA,
        enabled = !lock || (!ui.deckA.playing && !ui.deckA.pendingStart),
        onLoad = onLoad,
    )
    DeckLoadButton(
        DeckId.B,
        settings.deckColorB,
        enabled = !lock || (!ui.deckB.playing && !ui.deckB.pendingStart),
        onLoad = onLoad,
    )
}

@Composable
private fun DeckLoadButton(deck: DeckId, colorArgb: Int, enabled: Boolean, onLoad: (DeckId) -> Unit) {
    val color = Color(colorArgb)
    Button(
        onClick = { onLoad(deck) },
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = deckInk(color)),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(if (deck == DeckId.A) "A" else "B", maxLines = 1)
    }
}

/** First grid time at or after [fromMs], including beats before the detected first kick. */
private fun gridStart(firstBeatMs: Long, period: Float, fromMs: Float): Float {
    if (period <= 0f) return firstBeatMs.toFloat()
    val origin = firstBeatMs.toFloat()
    val steps = floor((fromMs - origin) / period).toInt()
    var at = origin + steps * period
    if (at < fromMs) at += period
    return at
}

private fun deckInk(color: Color): Color {
    val luminance = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    return if (luminance > 0.62f) Color(0xFF1A1A1A) else Color.White
}

@Composable
fun WaveformView(
    waveform: Waveform?,
    positionMs: Long,
    durationMs: Long,
    cues: List<Long?>,
    cueMs: Long?,
    firstBeatMs: Long?,
    bpm: Float?,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    windowMs: Long = WAVEFORM_WINDOW_DEFAULT_MS,
    onWindowMs: ((Long) -> Unit)? = null,
    style: WaveformStyle = WaveformStyle.THREE_BAND,
    downbeatBeatIndex: Int = 0,
    anchor: PositionAnchor? = null,
    playheadPlace: PlayheadPlace = PlayheadPlace.CENTER,
    topPlayheadScreenY: Float = Float.NaN,
) {
    val callback = rememberUpdatedState(onSeek)
    val positionState = rememberUpdatedState(positionMs)
    val durationState = rememberUpdatedState(durationMs)
    val windowState = rememberUpdatedState(windowMs)
    val onWindow = rememberUpdatedState(onWindowMs)
    val wave = WAVEFORM_INK
    val beat = WAVEFORM_BEAT
    var playedMs by remember(positionMs) { mutableStateOf(positionMs.toDouble()) }
    val reportedMs = rememberUpdatedState(positionMs)
    LaunchedEffect(anchor) {
        val current = anchor
        if (current == null || !current.playing) {
            playedMs = reportedMs.value.toDouble()
            return@LaunchedEffect
        }
        var offset = 0.0
        var lastFrame = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastFrame == 0L) 16.0 else (now - lastFrame) / 1_000_000.0
                lastFrame = now
                val predicted = current.positionMs + (now - current.atNanos) / 1_000_000.0 * current.rate
                val error = reportedMs.value.toDouble() - predicted
                if (kotlin.math.abs(error) >= 20.0) {
                    offset = 0.0
                    playedMs = reportedMs.value.toDouble()
                } else {
                    val blend = (dt / 200.0).coerceIn(0.0, 1.0)
                    offset += (error - offset) * blend
                    playedMs = predicted + offset
                }
            }
        }
    }
    val tiles = remember { WaveformTileCache() }
    var tileGeneration by remember { mutableIntStateOf(0) }
    val waveformId = waveform?.let { System.identityHashCode(it) }
    LaunchedEffect(waveformId, style, windowMs) { tiles.clearTiles(); tileGeneration++ }
    var viewWidth by remember { mutableIntStateOf(0) }
    var viewHeight by remember { mutableIntStateOf(0) }
    var waveTopInWindow by remember { mutableFloatStateOf(Float.NaN) }
    val tileMs = if (vertical && viewHeight > 0) 512.0 * windowMs.toDouble().coerceAtLeast(1.0) / viewHeight else 0.0
    val density = LocalDensity.current
    val topOffsetPx = if (!topPlayheadScreenY.isNaN() && !waveTopInWindow.isNaN()) {
        (topPlayheadScreenY - waveTopInWindow).coerceAtLeast(0f)
    } else {
        with(density) { PlayheadPlace.TOP_FALLBACK_OFFSET_DP.dp.toPx() }
    }
    val playheadAnchor = playheadPlace.anchor(viewHeight.toFloat(), topOffsetPx)
    val visibleTiles = if (tileMs > 0.0) {
        val span = windowMs.toDouble().coerceAtLeast(1.0)
        val first = kotlin.math.floor((playedMs - playheadAnchor * span) / tileMs).toInt()
        val last = kotlin.math.floor((playedMs + (1f - playheadAnchor) * span) / tileMs).toInt()
        first..last
    } else {
        0..0
    }
    LaunchedEffect(waveform, style, windowMs, viewWidth, viewHeight, vertical, visibleTiles.first, visibleTiles.last, playheadPlace) {
        val wave = waveform ?: return@LaunchedEffect
        if (viewWidth <= 0 || viewHeight <= 0 || wave.data.bucketCount(0) <= 0) return@LaunchedEffect
        if (!vertical) {
            val key = "$waveformId|$style|$viewWidth|$viewHeight"
            if (tiles.overviewKey == key) return@LaunchedEffect
            val image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                renderWaveBitmap(wave, style, 0.0, durationMs.toDouble().coerceAtLeast(1.0), viewWidth, viewHeight, vertical = false)
            }
            tiles.overview = image
            tiles.overviewKey = key
            tileGeneration++
            return@LaunchedEffect
        }
        val span = windowMs.toDouble().coerceAtLeast(1.0)
        val step = 512.0 * span / viewHeight.coerceAtLeast(1)
        for (index in visibleTiles) {
            val key = "$waveformId|$style|$windowMs|$viewWidth|$index"
            if (tiles.tile(key) != null) continue
            val image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                renderWaveBitmap(wave, style, index * step, (index + 1) * step, viewWidth, 512, vertical = true)
            }
            tiles.putTile(key, image)
            tileGeneration++
        }
    }
    Box(
        modifier.onSizeChanged {
            viewWidth = it.width
            viewHeight = it.height
        }.onGloballyPositioned {
            waveTopInWindow = it.boundsInWindow().top
        }.clip(RoundedCornerShape(8.dp)).background(WAVEFORM_BACK).pointerInput(vertical, playheadPlace) {
            if (!vertical) {
                detectTapGestures { offset ->
                    val width = size.width.toFloat()
                    callback.value(if (width <= 0f) 0f else (offset.x / width).coerceIn(0f, 1f))
                }
            } else {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val spanAtDown = windowState.value
                    val positionAtDown = positionState.value
                    val lengthAtDown = durationState.value
                    var zooming = false
                    var dragging = false
                    var accumZoom = 1f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            zooming = true
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                accumZoom *= zoom
                                onWindow.value?.invoke(zoomWaveformWindow(spanAtDown, accumZoom))
                            }
                            event.changes.forEach { it.consume() }
                        } else if (!zooming && pressed.size == 1) {
                            val change = pressed[0]
                            val dy = change.position.y - down.position.y
                            if (!dragging && abs(dy) > viewConfiguration.touchSlop) dragging = true
                            if (dragging && lengthAtDown > 0L && size.height > 0) {
                                val span = windowState.value.toFloat().coerceAtLeast(1f)
                                val deltaMs = -dy / size.height * span
                                val next = (positionAtDown + deltaMs.toLong()).coerceIn(0L, lengthAtDown)
                                callback.value(next.toFloat() / lengthAtDown)
                                change.consume()
                            }
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                    if (!zooming && !dragging && lengthAtDown > 0L && size.height > 0) {
                        val fromAnchor = down.position.y / size.height - playheadAnchor
                        val time = positionAtDown + fromAnchor * spanAtDown
                        callback.value((time.toFloat() / lengthAtDown).coerceIn(0f, 1f))
                    }
                }
            }
        }.pointerInput(vertical) {
            if (vertical) return@pointerInput
            detectDragGestures { change, _ ->
                val width = size.width.toFloat()
                callback.value(if (width <= 0f) 0f else (change.position.x / width).coerceIn(0f, 1f))
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (waveform != null && waveform.data.bucketCount(0) > 0 && durationMs > 0L) {
                drawMeasuredWave(
                    waveform,
                    playedMs,
                    durationMs,
                    cues,
                    cueMs,
                    firstBeatMs,
                    bpm,
                    vertical,
                    windowMs,
                    style,
                    downbeatBeatIndex,
                    tiles,
                    tileGeneration,
                    playheadAnchor,
                )
                return@Canvas
            }
            val across = if (vertical) size.width else size.height
            val mid = across / 2f
            if (waveform == null || waveform.peaks.isEmpty() || durationMs <= 0L) {
                if (vertical) {
                    drawLine(wave, Offset(mid, 0f), Offset(mid, size.height), strokeWidth = 2f)
                    drawLine(
                        WAVEFORM_PLAYHEAD,
                        Offset(0f, size.height * playheadAnchor),
                        Offset(size.width, size.height * playheadAnchor),
                        strokeWidth = 4f,
                    )
                } else {
                    drawLine(wave, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 2f)
                }
            } else if (vertical) {
                val peaks = waveform.peaks
                val span = windowMs.toFloat().coerceAtLeast(1f)
                val position = positionMs.toFloat()
                fun yAt(timeMs: Float): Float = size.height * (playheadAnchor + (timeMs - position) / span)
                val visibleStart = position - playheadAnchor * span
                val visibleEnd = position + (1f - playheadAnchor) * span
                val bucketMs = durationMs.toFloat() / peaks.size
                val first = (visibleStart / bucketMs).toInt().coerceIn(0, peaks.lastIndex)
                val last = (visibleEnd / bucketMs).toInt().coerceIn(first, peaks.lastIndex)
                for (index in first..last) {
                    val amp = (peaks[index].toInt() and 0xFF) / 255f
                    val thickness = amp * (across * 0.46f)
                    val top = yAt(index * bucketMs)
                    val bottom = yAt((index + 1) * bucketMs)
                    val barTop = top.coerceAtLeast(0f)
                    val barBottom = bottom.coerceAtMost(size.height)
                    if (barBottom > barTop) {
                        drawRect(waveform.bandColor(index, wave), Offset(mid - thickness, barTop), Size(thickness * 2f, barBottom - barTop))
                    }
                }
                if (bpm != null && bpm > 0f && firstBeatMs != null) {
                    val period = 60_000f / bpm
                    var beatAt = gridStart(firstBeatMs, period, visibleStart)
                    while (beatAt <= visibleEnd && beatAt <= durationMs) {
                        if (beatAt >= 0f) {
                            val y = yAt(beatAt)
                            if (y in 0f..size.height) {
                                drawLine(beat, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
                            }
                        }
                        beatAt += period
                    }
                }
                cues.forEachIndexed { index, cue ->
                    if (cue != null && cue.toFloat() in visibleStart..visibleEnd) {
                        val y = yAt(cue.toFloat())
                        if (y in 0f..size.height) {
                            drawLine(CueColors[index], Offset(0f, y), Offset(size.width, y), strokeWidth = 3f)
                        }
                    }
                }
                if (cueMs != null && cueMs.toFloat() in visibleStart..visibleEnd) {
                    val y = yAt(cueMs.toFloat())
                    if (y in 0f..size.height) {
                        drawLine(WAVEFORM_CUE, Offset(0f, y), Offset(size.width, y), strokeWidth = 3f)
                    }
                }
                val y = size.height * playheadAnchor
                drawLine(WAVEFORM_PLAYHEAD, Offset(0f, y), Offset(size.width, y), strokeWidth = 4f)
            } else {
                val peaks = waveform.peaks
                val step = size.width / peaks.size
                for (index in peaks.indices) {
                    val amp = (peaks[index].toInt() and 0xFF) / 255f
                    val thickness = amp * (across * 0.46f)
                    drawRect(waveform.bandColor(index, wave), Offset(index * step, mid - thickness), Size(step.coerceAtLeast(1f), thickness * 2f))
                }
                if (bpm != null && bpm > 0f && firstBeatMs != null) {
                    val period = 60_000f / bpm
                    var beatAt = gridStart(firstBeatMs, period, 0f)
                    var drawn = 0
                    while (beatAt < durationMs && drawn < 4_000) {
                        if (beatAt >= 0f) {
                            val x = beatAt / durationMs * size.width
                            drawLine(beat, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        }
                        beatAt += period
                        drawn++
                    }
                }
                cues.forEachIndexed { index, cue ->
                    if (cue != null) {
                        val x = cue.toFloat() / durationMs * size.width
                        drawLine(CueColors[index], Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
                    }
                }
                if (cueMs != null) {
                    val x = cueMs.toFloat() / durationMs * size.width
                    drawLine(WAVEFORM_CUE, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
                }
                val x = positionMs.toFloat() / durationMs * size.width
                drawLine(WAVEFORM_PLAYHEAD, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
            }
        }
        if (vertical && onWindowMs != null) {
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = { onWindowMs(zoomWaveformWindow(windowMs, 1.4f)) },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.waveform_zoom_in), tint = Color.White)
                }
                IconButton(
                    onClick = { onWindowMs(zoomWaveformWindow(windowMs, 1f / 1.4f)) },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.waveform_zoom_out), tint = Color.White)
                }
            }
        }
    }
}

private fun DrawScope.drawMeasuredWave(
    waveform: Waveform,
    positionMs: Double,
    durationMs: Long,
    cues: List<Long?>,
    cueMs: Long?,
    firstBeatMs: Long?,
    bpm: Float?,
    vertical: Boolean,
    windowMs: Long,
    style: WaveformStyle,
    downbeatBeatIndex: Int,
    tiles: WaveformTileCache,
    tileGeneration: Int,
    playheadAnchor: Float = 0.5f,
) {
    if (tileGeneration < 0) return
    val data = waveform.data
    val playhead = if (vertical) Color(0xFFFF3C3C) else Color.White
    val playheadPx = if (vertical) 3f else 2f
    if (vertical) {
        val span = windowMs.toDouble().coerceAtLeast(1.0)
        val step = 512.0 * span / size.height.coerceAtLeast(1f)
        val waveformId = System.identityHashCode(waveform)
        val first = kotlin.math.floor((positionMs - playheadAnchor * span) / step).toInt()
        val last = kotlin.math.floor((positionMs + (1f - playheadAnchor) * span) / step).toInt()
        var drawnTiles = 0
        val neededTiles = last - first + 1
        for (index in first..last) {
            if (tiles.tile("$waveformId|$style|$windowMs|${size.width.toInt()}|$index") != null) drawnTiles++
        }
        if (drawnTiles < neededTiles) {
            val level = WaveformAnalysis.mipmapLevel(span, data.bucketMs, size.height, data.levels.size)
            val rows = size.height.toInt().coerceAtLeast(1)
            for (row in 0 until rows) {
                val from = WaveformAnalysis.timeFor(row.toFloat(), positionMs, span, size.height, playheadAnchor)
                val to = WaveformAnalysis.timeFor((row + 1).toFloat(), positionMs, span, size.height, playheadAnchor)
                val sample = WaveformAnalysis.maxBetween(data, level, from, to)
                val y = row.toFloat()
                if (style == WaveformStyle.RGB) {
                    val color = WaveformAnalysis.rgbColor(sample.low, sample.mid, sample.high)
                    val half = WaveformAnalysis.rgbHalfWidth(sample.peak, size.width)
                    drawRect(Color(color.red, color.green, color.blue), Offset(size.width / 2f - half, y), Size(half * 2f, 1f))
                } else {
                    drawBand(sample.low, Color(0xFF2070FF), 0.47f, y, size.width)
                    drawBand(sample.mid, Color(0xFFFF961E), 0.40f, y, size.width)
                    drawBand(sample.high, Color(0xFFF5F5F5), 0.30f, y, size.width)
                }
            }
        } else {
            for (index in first..last) {
                val image = tiles.tile("$waveformId|$style|$windowMs|${size.width.toInt()}|$index") ?: continue
                val y = size.height * (playheadAnchor + ((index * step - positionMs) / span).toFloat())
                drawImage(image, Offset(0f, y))
            }
        }
        val visibleStart = positionMs - playheadAnchor * span
        val visibleEnd = positionMs + (1f - playheadAnchor) * span
        drawGridLines(
            firstBeatMs,
            bpm,
            downbeatBeatIndex,
            visibleStart,
            visibleEnd,
            durationMs,
            vertical = true,
            playheadAnchor = playheadAnchor,
            positionMs = positionMs,
            spanMs = span,
        )
        drawCues(
            cues,
            cueMs,
            positionMs,
            span,
            durationMs,
            vertical = true,
            playheadAnchor = playheadAnchor,
        )
        val y = (size.height * playheadAnchor).coerceIn(playheadPx / 2f, size.height - playheadPx / 2f)
        drawLine(playhead, Offset(0f, y), Offset(size.width, y), strokeWidth = playheadPx)
    } else {
        val cached = tiles.overview
        if (cached != null) {
            drawImage(cached, Offset.Zero)
        }
        val level = WaveformAnalysis.mipmapLevel(durationMs.toDouble(), data.bucketMs, size.width, data.levels.size)
        val columns = if (cached == null) size.width.toInt().coerceAtLeast(1) else 0
        for (column in 0 until columns) {
            val from = column.toDouble() / columns * durationMs
            val to = (column + 1).toDouble() / columns * durationMs
            val sample = WaveformAnalysis.maxBetween(data, level, from, to)
            val x = column.toFloat()
            if (style == WaveformStyle.RGB) {
                val color = WaveformAnalysis.rgbColor(sample.low, sample.mid, sample.high)
                val half = WaveformAnalysis.rgbHalfWidth(sample.peak, size.height)
                drawRect(
                    Color(color.red, color.green, color.blue),
                    Offset(x, size.height / 2f - half),
                    Size(1f, half * 2f),
                )
            } else {
                val low = WaveformAnalysis.bandHalfWidth(sample.low, size.height, 0.47f)
                val mid = WaveformAnalysis.bandHalfWidth(sample.mid, size.height, 0.40f)
                val high = WaveformAnalysis.bandHalfWidth(sample.high, size.height, 0.30f)
                drawRect(Color(0xFF2070FF), Offset(x, size.height / 2f - low), Size(1f, low * 2f))
                drawRect(Color(0xFFFF961E), Offset(x, size.height / 2f - mid), Size(1f, mid * 2f))
                drawRect(Color(0xFFF5F5F5), Offset(x, size.height / 2f - high), Size(1f, high * 2f))
            }
        }
        val played = (positionMs / durationMs * size.width).toFloat().coerceIn(0f, size.width)
        drawRect(Color.Black.copy(alpha = 0.45f), Offset.Zero, Size(played, size.height))
        drawGridLines(firstBeatMs, bpm, downbeatBeatIndex, 0.0, durationMs.toDouble(), durationMs, vertical = false)
        drawCues(cues, cueMs, 0.0, durationMs.toDouble(), durationMs, vertical = false)
        drawLine(playhead, Offset(played, 0f), Offset(played, size.height), strokeWidth = playheadPx)
    }
}

private fun DrawScope.drawBand(value: Float, color: Color, fraction: Float, y: Float, width: Float) {
    val half = WaveformAnalysis.bandHalfWidth(value, width, fraction)
    drawRect(color, Offset(width / 2f - half, y), Size(half * 2f, 1f))
}

private fun DrawScope.drawGridLines(
    firstBeatMs: Long?,
    bpm: Float?,
    downbeatBeatIndex: Int,
    fromMs: Double,
    toMs: Double,
    durationMs: Long,
    vertical: Boolean,
    playheadAnchor: Float = 0.5f,
    positionMs: Double = (fromMs + toMs) / 2.0,
    spanMs: Double = (toMs - fromMs).coerceAtLeast(1.0),
) {
    if (bpm == null || bpm <= 0f || firstBeatMs == null) return
    val period = 60_000.0 / bpm
    var beatAt = gridStart(firstBeatMs, period.toFloat(), fromMs.toFloat()).toDouble()
    var index = kotlin.math.round((beatAt - firstBeatMs) / period).toInt()
    var drawn = 0
    while (beatAt <= toMs && beatAt <= durationMs && drawn < 4_000) {
        if (beatAt >= 0.0) {
            val bar = Math.floorMod(index - downbeatBeatIndex, 4) == 0
            val color = Color.White.copy(alpha = if (bar) 0.95f else 0.62f)
            val stroke = if (bar) 2.5f else 1.5f
            val halo = Color.Black.copy(alpha = if (bar) 0.70f else 0.45f)
            if (vertical) {
                val y = size.height * (playheadAnchor + ((beatAt - positionMs) / spanMs).toFloat())
                if (y in 0f..size.height) {
                    drawLine(halo, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke + 2.5f)
                    drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
                }
            } else {
                val x = (beatAt / durationMs * size.width).toFloat()
                drawLine(halo, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke + 2f)
                drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
            }
        }
        beatAt += period
        index++
        drawn++
    }
}

private fun DrawScope.drawCues(
    cues: List<Long?>,
    cueMs: Long?,
    originMs: Double,
    spanMs: Double,
    durationMs: Long,
    vertical: Boolean,
    playheadAnchor: Float = 0.5f,
) {
    fun place(time: Long, color: Color) {
        val visible = if (vertical) {
            time.toDouble() in (originMs - playheadAnchor * spanMs)..(originMs + (1f - playheadAnchor) * spanMs)
        } else {
            true
        }
        if (!visible || durationMs <= 0L) return
        val coord = if (vertical) {
            size.height * (playheadAnchor + ((time - originMs) / spanMs).toFloat())
        } else {
            time.toFloat() / durationMs * size.width
        }
        if (vertical) {
            if (coord !in 0f..size.height) return
            drawLine(color, Offset(0f, coord), Offset(size.width, coord), strokeWidth = 3f)
            val tip = 8f * density
            val path = Path().apply {
                moveTo(size.width, coord)
                lineTo(size.width - tip, coord - tip / 2f)
                lineTo(size.width - tip, coord + tip / 2f)
                close()
            }
            drawPath(path, color)
        } else {
            drawLine(color, Offset(coord, 0f), Offset(coord, size.height), strokeWidth = 3f)
            val tip = 8f * density
            val path = Path().apply {
                moveTo(coord, 0f)
                lineTo(coord - tip / 2f, tip)
                lineTo(coord + tip / 2f, tip)
                close()
            }
            drawPath(path, color)
        }
    }
    cues.forEachIndexed { index, cue -> if (cue != null) place(cue, CueColors[index]) }
    if (cueMs != null) place(cueMs, WAVEFORM_CUE)
}

private val WAVEFORM_BACK = Color(0xFF12141A)
private val WAVEFORM_INK = Color.White.copy(alpha = 0.9f)
private val WAVEFORM_BEAT = Color.White.copy(alpha = 0.28f)
private val WAVEFORM_PLAYHEAD = Color.White
private val WAVEFORM_CUE = Color(0xFFFFE08A)

private fun Waveform.bandColor(index: Int, fallback: Color): Color {
    if (index < 0 || peaks.isEmpty()) return fallback
    return fallback
}

const val WAVEFORM_WINDOW_DEFAULT_MS = 2_800L
const val WAVEFORM_WINDOW_MIN_MS = 2_000L
const val WAVEFORM_WINDOW_MAX_MS = 60_000L

fun zoomWaveformWindow(currentMs: Long, zoomInFactor: Float): Long {
    val factor = zoomInFactor.coerceAtLeast(0.05f)
    return (currentMs / factor).toLong().coerceIn(WAVEFORM_WINDOW_MIN_MS, WAVEFORM_WINDOW_MAX_MS)
}

@Composable
fun CuePads(
    cues: List<Long?>,
    enabled: Boolean,
    gateCue: Boolean,
    onCue: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onGateHold: (Int) -> Unit,
) {
    var shift by remember { mutableStateOf(false) }
    val shiftDown = rememberUpdatedState(shift)
    val gate = rememberUpdatedState(gateCue)
    val cueAction = rememberUpdatedState(onCue)
    val deleteAction = rememberUpdatedState(onDelete)
    val holdAction = rememberUpdatedState(onGateHold)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        ShiftButton(
            enabled = enabled,
            pressed = shift,
            onDown = { shift = true },
            onUp = { shift = false },
        )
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
                        if (!enabled) return@pointerInput
                        detectTapGestures(
                            onPress = {
                                if (shiftDown.value) {
                                    if (position != null) deleteAction.value(slot)
                                    tryAwaitRelease()
                                } else {
                                    cueAction.value(slot)
                                    if (gate.value && position != null) {
                                        val released = withTimeoutOrNull(CuePoints.HOLD_MS) {
                                            tryAwaitRelease()
                                            true
                                        }
                                        if (released == null) {
                                            holdAction.value(slot)
                                            tryAwaitRelease()
                                        }
                                    } else {
                                        tryAwaitRelease()
                                    }
                                }
                            },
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
private fun ShiftButton(enabled: Boolean, pressed: Boolean, onDown: () -> Unit, onUp: () -> Unit) {
    val down = rememberUpdatedState(onDown)
    val up = rememberUpdatedState(onUp)
    val scheme = MaterialTheme.colorScheme
    val highlighted = enabled && pressed
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (highlighted) scheme.primary else scheme.surfaceVariant)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        down.value()
                        try {
                            tryAwaitRelease()
                        } finally {
                            up.value()
                        }
                    },
                )
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.shift),
            color = when {
                !enabled -> scheme.onSurface.copy(alpha = 0.38f)
                highlighted -> scheme.onPrimary
                else -> scheme.onSurface
            },
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
fun DragHandle(onDelta: (Float) -> Unit, onEnd: () -> Unit) {
    val deltaState = rememberUpdatedState(onDelta)
    val endState = rememberUpdatedState(onEnd)
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                return if (source == NestedScrollSource.UserInput) Offset(0f, available.y) else Offset.Zero
            }
        }
    }
    Box(
        Modifier
            .size(40.dp)
            .nestedScroll(nested)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            deltaState.value(change.position.y - change.previousPosition.y)
                        }
                    } finally {
                        endState.value()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.DragIndicator,
            contentDescription = stringResource(R.string.reorder),
        )
    }
}

@Composable
fun ScreenColumn(onOpenPlayer: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        NowBar(onOpenPlayer)
    }
}

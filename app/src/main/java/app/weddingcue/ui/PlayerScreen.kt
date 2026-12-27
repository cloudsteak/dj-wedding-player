package app.weddingcue.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.core.content.ContextCompat
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.engine.CuePoints
import app.weddingcue.engine.GridEdit
import app.weddingcue.engine.DeckUi
import app.weddingcue.engine.EngineUi
import app.weddingcue.midi.MidiLink
import app.weddingcue.model.DeckId
import app.weddingcue.model.DeckView
import app.weddingcue.model.EqBand
import app.weddingcue.model.OutputKind
import app.weddingcue.model.PlayMode
import app.weddingcue.model.QuantizeStep

@Composable
fun PlayerScreen(
    onLibrary: (DeckId?) -> Unit,
    onBrowse: (DeckId) -> Unit,
    onPlaylists: () -> Unit,
    onQueue: () -> Unit,
    onSettings: (section: String?) -> Unit,
    onHelp: () -> Unit,
) {
    val graph = LocalGraph.current
    val ui by graph.engine.ui.collectAsState()
    val settings by graph.settings.state.collectAsState()
    val output by graph.outputs.state.collectAsState()
    val midi by graph.midi.state.collectAsState()
    val context = LocalContext.current
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Bottom,
            ) {
                ToolSection(stringResource(R.string.section_mode)) {
                    IconTool(
                        Icons.Filled.TouchApp,
                        stringResource(R.string.icon_manual),
                        stringResource(R.string.mode_manual),
                        ui.mode == PlayMode.MANUAL,
                    ) {
                        graph.engine.setMode(PlayMode.MANUAL)
                    }
                    IconTool(
                        Icons.AutoMirrored.Filled.PlaylistPlay,
                        stringResource(R.string.icon_playlist),
                        stringResource(R.string.mode_playlist),
                        ui.mode == PlayMode.PLAYLIST,
                    ) {
                        if (ui.mode != PlayMode.PLAYLIST) {
                            graph.engine.setMode(PlayMode.PLAYLIST)
                        }
                        if (!graph.engine.hasActivePlaylist()) {
                            onPlaylists()
                        }
                    }
                    IconTool(
                        Icons.Filled.Queue,
                        stringResource(R.string.icon_queue),
                        stringResource(R.string.mode_queue),
                        ui.mode == PlayMode.QUEUE,
                    ) {
                        graph.engine.setMode(PlayMode.QUEUE)
                    }
                }
                SectionDivider()
                ToolSection(stringResource(R.string.section_mix)) {
                    val manual = ui.mode == PlayMode.MANUAL
                    val autoMixOn = if (ui.mode == PlayMode.QUEUE) ui.queueAutoMix else ui.playlistAutoMix
                    IconTool(
                        Icons.Filled.SwapHoriz,
                        stringResource(R.string.icon_auto_mix),
                        stringResource(R.string.auto_mix),
                        !manual && autoMixOn,
                        enabled = !manual,
                    ) {
                        if (ui.mode == PlayMode.QUEUE) graph.engine.setQueueAutoMix(!autoMixOn) else graph.engine.setPlaylistAutoMix(!autoMixOn)
                    }
                    IconTool(
                        Icons.Filled.Repeat,
                        stringResource(R.string.icon_playlist_loop),
                        stringResource(R.string.playlist_loop_hint),
                        ui.mode == PlayMode.PLAYLIST && ui.playlistLoop,
                        enabled = ui.mode == PlayMode.PLAYLIST,
                    ) {
                        graph.engine.setPlaylistLoop(!ui.playlistLoop)
                    }
                    IconTool(
                        Icons.Filled.Sync,
                        stringResource(R.string.icon_auto_sync),
                        stringResource(R.string.auto_sync),
                        ui.autoSync,
                    ) {
                        graph.engine.setAutoSync(!ui.autoSync)
                    }
                    val quantizeLabel = if (!settings.quantize) {
                        stringResource(R.string.icon_quantize)
                    } else {
                        when (settings.quantizeStep) {
                            QuantizeStep.QUARTER -> stringResource(R.string.quantize_quarter)
                            QuantizeStep.HALF -> stringResource(R.string.quantize_half)
                            QuantizeStep.BEAT -> stringResource(R.string.quantize_beat)
                        }
                    }
                    IconTool(
                        Icons.Filled.GridOn,
                        quantizeLabel,
                        stringResource(R.string.quantize_body),
                        settings.quantize,
                    ) {
                        graph.settings.setQuantize(!settings.quantize)
                    }
                }
                SectionDivider()
                ToolSection(stringResource(R.string.section_view)) {
                    IconTool(
                        Icons.Filled.GraphicEq,
                        stringResource(R.string.icon_waveform),
                        stringResource(R.string.view_waveform),
                        ui.view == DeckView.WAVEFORM,
                    ) {
                        graph.engine.setView(DeckView.WAVEFORM)
                    }
                    IconTool(
                        Icons.Filled.Album,
                        stringResource(R.string.icon_deck),
                        stringResource(R.string.view_deck),
                        ui.view == DeckView.DECK,
                    ) {
                        graph.engine.setView(DeckView.DECK)
                    }
                }
                SectionDivider()
                ToolSection(stringResource(R.string.section_music)) {
                    IconTool(
                        Icons.Filled.LibraryMusic,
                        stringResource(R.string.icon_library),
                        stringResource(R.string.library),
                    ) { onLibrary(null) }
                    IconTool(
                        Icons.AutoMirrored.Filled.FormatListBulleted,
                        stringResource(R.string.icon_playlists),
                        stringResource(R.string.playlists),
                    ) { onPlaylists() }
                    IconTool(
                        Icons.AutoMirrored.Filled.QueueMusic,
                        stringResource(R.string.icon_queue),
                        stringResource(R.string.mode_queue),
                    ) { onQueue() }
                }
                SectionDivider()
                ToolSection(stringResource(R.string.section_settings)) {
                    IconTool(
                        Icons.Filled.Settings,
                        stringResource(R.string.icon_settings),
                        stringResource(R.string.settings),
                    ) { onSettings(null) }
                }
                SectionDivider()
                ToolSection(stringResource(R.string.section_info)) {
                    StatusIcon(
                        outputIcon(output.kind),
                        stringResource(R.string.icon_output),
                        output.label.ifBlank { stringResource(R.string.output_tablet) },
                        onClick = { onSettings("output") },
                    )
                    ControllerStatus(midi.link, midiLabel(midi.link, midi.activeName))
                    StatusIcon(
                        Icons.Filled.LightMode,
                        stringResource(R.string.icon_awake),
                        if (settings.keepAwake) stringResource(R.string.awake_short) else stringResource(R.string.keep_awake),
                        settings.keepAwake,
                    )
                    BatteryHelpStack(onHelp = onHelp)
                }
            }
            MasterControl(
                value = ui.mixer.master,
                meter = ui.masterMeter,
                linkedToSystemVolume = settings.masterControlsSystemVolume,
                onChange = graph.engine::setMaster,
            )
        }
        val banner = ui.banner ?: output.message
        if (banner != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(banner, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = {
                    graph.engine.dismissBanner()
                    graph.outputs.dismissMessage()
                }) { Text(stringResource(R.string.confirm)) }
            }
        }
        GridUpdateWarning()
        var waveformWindowMs by rememberSaveable { mutableLongStateOf(WAVEFORM_WINDOW_DEFAULT_MS) }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val colorA = Color(settings.deckColorA)
            val colorB = Color(settings.deckColorB)
            var topPlayheadScreenY by remember { mutableFloatStateOf(Float.NaN) }
            ChannelStrip(
                label = "A",
                accent = colorA,
                auto = ui.mixer.gainAutoA,
                gain = ui.displayedGainA,
                hi = ui.mixer.eqHiA,
                mid = ui.mixer.eqMidA,
                low = ui.mixer.eqLowA,
                channel = ui.mixer.channelA,
                meter = ui.meterA,
                onAuto = { graph.engine.setGainAuto(DeckId.A, it) },
                onGain = { graph.engine.setGainKnob(DeckId.A, it) },
                onEq = { band, value -> graph.engine.setEq(DeckId.A, band, value) },
                onChannel = { graph.engine.setChannel(DeckId.A, it, fromUser = true) },
                onLowToChannelMidY = { topPlayheadScreenY = it },
                modifier = Modifier.width(148.dp).fillMaxHeight(),
            )
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DeckPane(
                        ui.deckA,
                        ui,
                        colorA,
                        Modifier.weight(1f),
                        waveformWindowMs = waveformWindowMs,
                        onWaveformWindowMs = { waveformWindowMs = it },
                        onLoad = { onBrowse(DeckId.A) },
                        topPlayheadScreenY = topPlayheadScreenY,
                    )
                    DeckPane(
                        ui.deckB,
                        ui,
                        colorB,
                        Modifier.weight(1f),
                        waveformWindowMs = waveformWindowMs,
                        onWaveformWindowMs = { waveformWindowMs = it },
                        onLoad = { onBrowse(DeckId.B) },
                        topPlayheadScreenY = topPlayheadScreenY,
                    )
                }
                Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                    var crossfaderWidthPx by remember { mutableFloatStateOf(0f) }
                    Crossfader(
                        value = ui.mixer.crossfader,
                        onChange = { raw ->
                            val travel = crossfaderWidthPx.coerceAtLeast(1f)
                            val snapped = if (
                                crossfaderWidthPx > 0f &&
                                kotlin.math.abs(raw - 0.5f) * travel <= 5f
                            ) {
                                0.5f
                            } else {
                                raw
                            }
                            graph.engine.setCrossfader(snapped, fromUser = true)
                        },
                        modifier = Modifier
                            .width(520.dp)
                            .onSizeChanged { crossfaderWidthPx = it.width.toFloat() },
                    )
                }
            }
            ChannelStrip(
                label = "B",
                accent = colorB,
                auto = ui.mixer.gainAutoB,
                gain = ui.displayedGainB,
                hi = ui.mixer.eqHiB,
                mid = ui.mixer.eqMidB,
                low = ui.mixer.eqLowB,
                channel = ui.mixer.channelB,
                meter = ui.meterB,
                onAuto = { graph.engine.setGainAuto(DeckId.B, it) },
                onGain = { graph.engine.setGainKnob(DeckId.B, it) },
                onEq = { band, value -> graph.engine.setEq(DeckId.B, band, value) },
                onChannel = { graph.engine.setChannel(DeckId.B, it, fromUser = true) },
                modifier = Modifier.width(148.dp).fillMaxHeight(),
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                statusText(ui),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Box(Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IconTool(
    icon: ImageVector,
    label: String,
    tooltip: String = label,
    selected: Boolean = false,
    enabled: Boolean = true,
    showLabel: Boolean = true,
    onClick: () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(min = 40.dp, max = 64.dp)) {
            if (selected) {
                FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
                    Icon(icon, contentDescription = tooltip, modifier = Modifier.size(22.dp))
                }
            } else {
                IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
                    Icon(icon, contentDescription = tooltip, modifier = Modifier.size(22.dp))
                }
            }
            if (showLabel) IconCaption(label)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusIcon(
    icon: ImageVector,
    label: String,
    tooltip: String = label,
    active: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(min = 52.dp, max = 64.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(
                    icon,
                    contentDescription = tooltip,
                    modifier = Modifier.size(22.dp),
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconCaption(label)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControllerStatus(link: MidiLink, detail: String) {
    val connected = link != MidiLink.NONE
    val method = when (link) {
        MidiLink.WIRED -> Icons.Filled.Cable
        MidiLink.BLUETOOTH -> Icons.Filled.Bluetooth
        MidiLink.NONE -> Icons.Filled.LinkOff
    }
    val methodTip = when (link) {
        MidiLink.WIRED -> stringResource(R.string.midi_wired)
        MidiLink.BLUETOOTH -> stringResource(R.string.midi_bluetooth)
        MidiLink.NONE -> stringResource(R.string.midi_none)
    }
    MarkedIcon(
        Icons.Filled.SportsEsports,
        stringResource(R.string.icon_controller),
        detail,
        connected,
        slash = !connected,
    )
    MarkedIcon(
        method,
        stringResource(R.string.icon_link),
        methodTip,
        connected,
        slash = false,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarkedIcon(
    icon: ImageVector,
    label: String,
    tooltip: String,
    connected: Boolean,
    slash: Boolean,
) {
    val tint = if (connected) Color(0xFF3DDC84) else Color(0xFFE35D5D)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(min = 52.dp, max = 64.dp)) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = tooltip, tint = tint, modifier = Modifier.size(22.dp))
                if (slash) {
                    Canvas(Modifier.size(22.dp)) {
                        drawLine(
                            color = Color(0xFFE35D5D),
                            start = Offset(size.width * 0.08f, size.height * 0.92f),
                            end = Offset(size.width * 0.92f, size.height * 0.08f),
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
            IconCaption(label)
        }
    }
}

@Composable
private fun IconCaption(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
    )
}

private fun outputIcon(kind: OutputKind): ImageVector = when (kind) {
    OutputKind.TABLET -> Icons.Filled.Speaker
    OutputKind.JACK -> Icons.Filled.Headphones
    OutputKind.BLUETOOTH -> Icons.Filled.BluetoothAudio
    OutputKind.USB -> Icons.Filled.Usb
    OutputKind.USB_C -> Icons.Filled.Cable
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatteryHelpStack(onHelp: () -> Unit) {
    val context = LocalContext.current
    var percent by remember { mutableStateOf(readBatteryPercent(context)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                percent = readBatteryPercent(context, intent)
            }
        }
        context.registerReceiver(
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(min = 40.dp, max = 48.dp)) {
        Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) {
            Text(
                text = percent?.let { stringResource(R.string.battery_percent, it) }
                    ?: stringResource(R.string.battery_unknown),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
            )
        }
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { PlainTooltip { Text(stringResource(R.string.help)) } },
            state = rememberTooltipState(),
        ) {
            IconButton(
                onClick = onHelp,
                modifier = Modifier.padding(top = 4.dp).size(36.dp),
            ) {
                Icon(
                    Icons.Filled.HelpOutline,
                    contentDescription = stringResource(R.string.help),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

private fun readBatteryPercent(context: Context, intent: Intent? = null): Int? {
    if (intent != null) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) return (level * 100 + scale / 2) / scale
    }
    val capacity = context.getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    return capacity.takeIf { it in 0..100 }
}

@Composable
private fun ToolSection(title: String, content: @Composable RowScope.() -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Row(verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun SectionDivider() {
    Box(
        Modifier
            .padding(horizontal = 6.dp, vertical = 18.dp)
            .width(1.dp)
            .height(28.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
    )
}

@Composable
private fun TempoStrip(deck: DeckUi) {
    val engine = LocalGraph.current.engine
    val span = deck.tempoRange.percent.toFloat()
    val percent = ((deck.rate - 1.0) * 100.0).toFloat()
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Slider(
            value = percent.coerceIn(-span, span),
            onValueChange = { raw ->
                val snapped = if (kotlin.math.abs(raw) < 0.3f) 0f else raw
                engine.setTempoRate(deck.id, 1.0 + snapped / 100.0)
            },
            valueRange = -span..span,
            modifier = Modifier.weight(1f).height(28.dp),
        )
        TextButton(onClick = { engine.nudgeTempo(deck.id, -1) }) { Text("−") }
        TextButton(onClick = { engine.nudgeTempo(deck.id, 1) }) { Text("+") }
        TextButton(
            onClick = { engine.setMasterTempo(deck.id, !deck.masterTempo) },
            colors = ButtonDefaults.textButtonColors(
                containerColor = if (deck.masterTempo) scheme.primary else Color.Transparent,
                contentColor = if (deck.masterTempo) scheme.onPrimary else scheme.primary,
            ),
        ) {
            Text(stringResource(R.string.tempo_mt))
        }
        TextButton(onClick = { engine.cycleTempoRange(deck.id) }) {
            Text(stringResource(R.string.tempo_range, deck.tempoRange.percent.toInt()))
        }
        TextButton(onClick = { engine.resetTempo(deck.id) }) { Text(stringResource(R.string.tempo_reset)) }
    }
}

@Composable
private fun BpmReadout(deck: DeckUi) {
    val bpm = deck.bpm
    val engine = LocalGraph.current.engine
    var menu by remember { mutableStateOf(false) }
    var bpmDialog by remember { mutableStateOf(false) }
    var bpmText by remember { mutableStateOf("") }
    Row(
        modifier = Modifier.height(32.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        val shown = deck.effectiveBpm?.toFloat() ?: bpm
        val percent = (deck.rate - 1.0) * 100.0
        Text(
            shown?.let {
                val base = stringResource(if (deck.tempoStable) R.string.bpm_value else R.string.bpm_unstable, it)
                if (kotlin.math.abs(percent) < 0.005) base else base + String.format(java.util.Locale.US, " %+5.2f%%", percent)
            } ?: "—",
            color = if (deck.syncLocked) MaterialTheme.colorScheme.primary else Color.Unspecified,
            style = MaterialTheme.typography.labelMedium,
        )
        if (bpm != null && deck.firstBeatMs != null) {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.MoreVert, stringResource(R.string.grid_menu))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_double)) },
                    onClick = { menu = false; engine.editGrid(deck.id) { GridEdit.timesTwo(it) } },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_half)) },
                    onClick = { menu = false; engine.editGrid(deck.id) { GridEdit.half(it) } },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_shift_plus_1)) },
                    onClick = { menu = false; engine.editGrid(deck.id) { GridEdit.shift(it, 1L) } },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_shift_minus_1)) },
                    onClick = { menu = false; engine.editGrid(deck.id) { GridEdit.shift(it, -1L) } },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_shift_plus_10)) },
                    onClick = { menu = false; engine.editGrid(deck.id) { GridEdit.shift(it, 10L) } },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_shift_minus_10)) },
                    onClick = { menu = false; engine.editGrid(deck.id) { GridEdit.shift(it, -10L) } },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_downbeat_here)) },
                    onClick = {
                        menu = false
                        engine.editGrid(deck.id) { GridEdit.downbeatHere(it, deck.positionMs) }
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_bpm)) },
                    onClick = {
                        menu = false
                        bpmText = String.format(java.util.Locale.US, "%.2f", bpm)
                        bpmDialog = true
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_reset)) },
                    onClick = { menu = false; engine.resetGrid(deck.id) },
                )
            }
        }
    }
    if (bpmDialog) {
        AlertDialog(
            onDismissRequest = { bpmDialog = false },
            title = { Text(stringResource(R.string.grid_bpm_title)) },
            text = {
                OutlinedTextField(
                    value = bpmText,
                    onValueChange = { bpmText = it },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = bpmText.replace(',', '.').toDoubleOrNull()
                    if (parsed != null) engine.editGrid(deck.id) { GridEdit.setBpm(it, parsed) }
                    bpmDialog = false
                }) { Text(stringResource(R.string.grid_save)) }
            },
            dismissButton = {
                TextButton(onClick = { bpmDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun DeckPane(
    deck: DeckUi,
    ui: EngineUi,
    accent: Color,
    modifier: Modifier,
    waveformWindowMs: Long,
    onWaveformWindowMs: (Long) -> Unit,
    onLoad: () -> Unit,
    topPlayheadScreenY: Float = Float.NaN,
) {
    val engine = LocalGraph.current.engine
    val title = if (deck.empty) stringResource(R.string.no_track) else deck.title
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(accent))
        Text(title, color = accent, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (deck.sourceLost) {
            Text(
                stringResource(R.string.emergency_loop_short),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
            )
        }
        Text(
            namedArtist(deck.artist) ?: " ",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val playing = deck.playing || deck.pendingStart
        val playLabel = stringResource(if (playing) R.string.pause else R.string.play)
        val playIcon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow
        val atCue = !deck.empty && !playing &&
            kotlin.math.abs(deck.positionMs - deck.cueMs) <= CuePoints.TOLERANCE_MS
        val hotCueColor = smartCueColor(deck)
        if (ui.view == DeckView.DECK) {
            Text(
                formatClock((deck.durationMs - deck.positionMs).coerceAtLeast(0L)),
                style = MaterialTheme.typography.displaySmall,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    DeckAction(
                        playIcon,
                        playLabel,
                        filled = true,
                        enabled = !deck.empty,
                        wide = true,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        engine.toggle(deck.id)
                    }
                }
                CueButton(!deck.empty, atCue, hotCueColor, { engine.cueDown(deck.id) }, { engine.cueUp(deck.id) })
            }
        }
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(formatClock(deck.positionMs), style = MaterialTheme.typography.labelMedium)
            BpmReadout(deck)
            Text("−${formatClock((deck.durationMs - deck.positionMs).coerceAtLeast(0L))}", style = MaterialTheme.typography.labelMedium)
        }
        TempoStrip(deck)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (ui.view == DeckView.WAVEFORM) {
                Box(Modifier.weight(1f)) {
                    DeckAction(
                        playIcon,
                        playLabel,
                        filled = true,
                        enabled = !deck.empty,
                        wide = true,
                        modifier = Modifier.fillMaxWidth(),
                    ) { engine.toggle(deck.id) }
                }
                CueButton(!deck.empty, atCue, hotCueColor, { engine.cueDown(deck.id) }, { engine.cueUp(deck.id) })
            }
            DeckAction(
                Icons.Filled.FileOpen,
                stringResource(R.string.load),
                filled = false,
                enabled = true,
                hint = stringResource(R.string.load_hint),
                onClick = onLoad,
            )
            DeckAction(
                Icons.Filled.Sync,
                stringResource(R.string.sync),
                filled = false,
                enabled = deck.syncEnabled,
                hint = stringResource(R.string.sync_hint),
            ) {
                engine.sync(deck.id)
            }
        }
        val gateCue = LocalGraph.current.settings.state.collectAsState().value.gateCue
        CuePads(
            cues = deck.cues,
            enabled = !deck.empty,
            gateCue = gateCue,
            onCue = { engine.onCue(deck.id, it, delete = false) },
            onDelete = { engine.onCue(deck.id, it, delete = true) },
            onGateHold = { slot -> deck.cues.getOrNull(slot)?.let { engine.playHeldCue(deck.id, it) } },
        )
        if (ui.view == DeckView.DECK) {
            Slider(
                value = if (deck.durationMs <= 0L) 0f else deck.positionMs.toFloat() / deck.durationMs,
                onValueChange = { engine.seekFraction(deck.id, it) },
                enabled = !deck.empty,
            )
            key(deck.trackId) {
                WaveformView(
                    waveform = deck.waveform,
                    positionMs = deck.positionMs,
                    durationMs = deck.durationMs,
                    cues = deck.cues,
                    cueMs = if (deck.empty) null else deck.cueMs,
                    firstBeatMs = deck.firstBeatMs,
                    bpm = deck.bpm,
                    onSeek = { engine.seekFraction(deck.id, it) },
                    style = LocalGraph.current.settings.state.collectAsState().value.waveformStyle,
                    downbeatBeatIndex = deck.downbeatBeatIndex,
                    anchor = deck.anchor,
                    modifier = Modifier.fillMaxWidth().height(36.dp),
                )
            }
        } else {
            key(deck.trackId) {
                WaveformView(
                    waveform = deck.waveform,
                    positionMs = deck.positionMs,
                    durationMs = deck.durationMs,
                    cues = deck.cues,
                    cueMs = if (deck.empty) null else deck.cueMs,
                    firstBeatMs = deck.firstBeatMs,
                    bpm = deck.bpm,
                    onSeek = { engine.seekFraction(deck.id, it) },
                    style = LocalGraph.current.settings.state.collectAsState().value.waveformStyle,
                    downbeatBeatIndex = deck.downbeatBeatIndex,
                    anchor = deck.anchor,
                    playheadPlace = LocalGraph.current.settings.state.collectAsState().value.playheadPlace,
                    topPlayheadScreenY = topPlayheadScreenY,
                    vertical = true,
                    windowMs = waveformWindowMs,
                    onWindowMs = onWaveformWindowMs,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CueButton(
    enabled: Boolean,
    armed: Boolean,
    hotCue: Color?,
    onDown: () -> Unit,
    onUp: () -> Unit,
) {
    val down = rememberUpdatedState(onDown)
    val up = rememberUpdatedState(onUp)
    var pressed by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val highlighted = enabled && (pressed || armed)
    val fill = when {
        hotCue != null && enabled -> hotCue
        highlighted -> scheme.primary
        else -> scheme.surface
    }
    val ink = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.38f)
        hotCue != null -> Color(0xFF1A1A1A)
        highlighted -> scheme.onPrimary
        else -> scheme.primary
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = fill,
        contentColor = ink,
        border = BorderStroke(1.dp, if (hotCue != null && enabled) hotCue else scheme.outline),
        modifier = Modifier.height(40.dp).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    pressed = true
                    down.value()
                    try {
                        tryAwaitRelease()
                    } finally {
                        pressed = false
                        up.value()
                    }
                },
            )
        },
    ) {
        Box(Modifier.fillMaxHeight().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.cue))
        }
    }
}

@Composable
private fun smartCueColor(deck: DeckUi): Color? {
    val smartCue = LocalGraph.current.settings.state.collectAsState().value.smartCue
    if (!smartCue || deck.empty) return null
    var slot = -1
    var nearest = Long.MAX_VALUE
    deck.cues.forEachIndexed { index, position ->
        if (position == null) return@forEachIndexed
        val distance = kotlin.math.abs(position - deck.cueMs)
        if (distance <= CuePoints.TOLERANCE_MS && distance < nearest) {
            slot = index
            nearest = distance
        }
    }
    return if (slot >= 0) CueColors[slot] else null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckAction(
    icon: ImageVector,
    label: String,
    filled: Boolean,
    enabled: Boolean,
    wide: Boolean = false,
    hint: String = label,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val buttonModifier = if (wide) Modifier.fillMaxWidth() else Modifier
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(hint) } },
        state = rememberTooltipState(),
        modifier = modifier,
    ) {
        if (filled) {
            Button(onClick = onClick, enabled = enabled, modifier = buttonModifier) {
                Icon(icon, contentDescription = label)
            }
        } else {
            OutlinedButton(onClick = onClick, enabled = enabled, modifier = buttonModifier) {
                Icon(icon, contentDescription = label)
            }
        }
    }
}

@Composable
private fun MasterControl(
    value: Float,
    meter: Float,
    linkedToSystemVolume: Boolean,
    onChange: (Float) -> Unit,
) {
    // Linked mode: same knob, but the normally blue arc/pointer turns red.
    val linkedAccent = Color(0xFFE35D5D)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.master), style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RotaryKnob(
                value = value,
                onChange = onChange,
                modifier = Modifier.size(64.dp),
                accent = if (linkedToSystemVolume) linkedAccent else null,
            )
            StereoMeter(meter, Modifier.height(64.dp))
        }
    }
}

@Composable
private fun ChannelStrip(
    label: String,
    accent: Color,
    auto: Boolean,
    gain: Float,
    hi: Float,
    mid: Float,
    low: Float,
    channel: Float,
    meter: Float,
    onAuto: (Boolean) -> Unit,
    onGain: (Float) -> Unit,
    onEq: (EqBand, Float) -> Unit,
    onChannel: (Float) -> Unit,
    modifier: Modifier,
    onLowToChannelMidY: ((Float) -> Unit)? = null,
) {
    var lowBottom by remember { mutableFloatStateOf(Float.NaN) }
    var channelTop by remember { mutableFloatStateOf(Float.NaN) }
    if (onLowToChannelMidY != null) {
        LaunchedEffect(lowBottom, channelTop) {
            if (!lowBottom.isNaN() && !channelTop.isNaN()) {
                onLowToChannelMidY((lowBottom + channelTop) / 2f)
            }
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TextButton(onClick = { onAuto(!auto) }) {
            Text(if (auto) stringResource(R.string.gain_auto) else stringResource(R.string.mode_manual))
        }
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                StackedKnob(stringResource(R.string.gain), gain, 0f..1f, onChange = onGain)
                StackedKnob(stringResource(R.string.eq_hi), hi, -1f..1f, onReset = { onEq(EqBand.HI, 0f) }) { onEq(EqBand.HI, it) }
                StackedKnob(stringResource(R.string.eq_mid), mid, -1f..1f, onReset = { onEq(EqBand.MID, 0f) }) { onEq(EqBand.MID, it) }
                StackedKnob(
                    stringResource(R.string.eq_low),
                    low,
                    -1f..1f,
                    onReset = { onEq(EqBand.LOW, 0f) },
                    labelModifier = Modifier.onGloballyPositioned { lowBottom = it.boundsInWindow().bottom },
                ) { onEq(EqBand.LOW, it) }
            }
            Box(Modifier.matchParentSize()) {
                LevelMeter(
                    meter,
                    Modifier
                        .align(if (label == "A") Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(
                            start = if (label == "A") 18.dp else 0.dp,
                            end = if (label == "B") 18.dp else 0.dp,
                        )
                        .width(12.dp)
                        .fillMaxHeight(),
                )
            }
        }
        Text(
            label,
            modifier = Modifier.onGloballyPositioned { channelTop = it.boundsInWindow().top },
            color = accent,
            style = MaterialTheme.typography.titleMedium,
        )
        VerticalFader(channel, onChannel, Modifier.width(36.dp).weight(1f))
    }
}

@Composable
private fun StackedKnob(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onReset: (() -> Unit)? = null,
    labelModifier: Modifier = Modifier,
    onChange: (Float) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        RotaryKnob(
            value = value,
            onChange = onChange,
            valueRange = valueRange,
            onReset = onReset,
            modifier = Modifier.size(40.dp),
        )
        Text(label, modifier = labelModifier, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun midiLabel(link: MidiLink, name: String?): String {
    val kind = when (link) {
        MidiLink.NONE -> stringResource(R.string.midi_none)
        MidiLink.WIRED -> stringResource(R.string.midi_wired)
        MidiLink.BLUETOOTH -> stringResource(R.string.midi_bluetooth)
    }
    return if (name.isNullOrBlank()) kind else stringResource(R.string.midi_named, kind, name)
}

@Composable
private fun statusText(ui: EngineUi): String {
    if (ui.status.mode == PlayMode.MANUAL) return stringResource(R.string.manual_mixing)
    if (ui.status.needsPlaylist) return stringResource(R.string.choose_playlist)
    if (ui.status.emptyCollection) {
        return if (ui.status.mode == PlayMode.QUEUE) stringResource(R.string.empty_queue) else stringResource(R.string.empty_playlist)
    }
    val name = if (ui.status.mode == PlayMode.QUEUE) {
        stringResource(R.string.mode_queue)
    } else {
        ui.status.playlistName ?: stringResource(R.string.mode_playlist)
    }
    val next = ui.status.nextTitle?.let { stringResource(R.string.next_track, it) } ?: stringResource(R.string.last_track)
    val countdown = ui.status.overlapCountdownMs?.let { stringResource(R.string.overlap_in, formatClock(it)) }
    val progress = ui.status.totalCount.takeIf { it > 0 }?.let {
        "(${ui.status.totalCount} - ${ui.status.playedCount} - ${ui.status.remainingCount})"
    }
    return listOfNotNull(name, next, countdown, progress).joinToString(" · ")
}

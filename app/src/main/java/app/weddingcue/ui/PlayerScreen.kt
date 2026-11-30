package app.weddingcue.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.engine.DeckUi
import app.weddingcue.engine.EngineUi
import app.weddingcue.midi.MidiLink
import app.weddingcue.model.DeckId
import app.weddingcue.model.DeckView
import app.weddingcue.model.EqBand
import app.weddingcue.model.PlayMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    onLibrary: (DeckId?) -> Unit,
    onPlaylists: () -> Unit,
    onQueue: () -> Unit,
    onSettings: () -> Unit,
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.CenterVertically))
            IconTool(Icons.Filled.TouchApp, stringResource(R.string.mode_manual), ui.mode == PlayMode.MANUAL) {
                graph.engine.setMode(PlayMode.MANUAL)
            }
            IconTool(Icons.AutoMirrored.Filled.PlaylistPlay, stringResource(R.string.mode_playlist), ui.mode == PlayMode.PLAYLIST) {
                graph.engine.setMode(PlayMode.PLAYLIST)
            }
            IconTool(Icons.Filled.Queue, stringResource(R.string.mode_queue), ui.mode == PlayMode.QUEUE) {
                graph.engine.setMode(PlayMode.QUEUE)
            }
            if (ui.mode != PlayMode.MANUAL) {
                val autoMixOn = if (ui.mode == PlayMode.QUEUE) ui.queueAutoMix else ui.playlistAutoMix
                IconTool(Icons.Filled.SwapHoriz, stringResource(R.string.auto_mix), autoMixOn) {
                    if (ui.mode == PlayMode.QUEUE) graph.engine.setQueueAutoMix(!autoMixOn) else graph.engine.setPlaylistAutoMix(!autoMixOn)
                }
                OverlapStepper(
                    seconds = if (ui.mode == PlayMode.QUEUE) ui.queueOverlap else ui.playlistOverlap,
                    onChange = { graph.engine.nudgeOverlap(it) },
                )
            }
            IconTool(Icons.Filled.Sync, stringResource(R.string.auto_sync), ui.autoSync) {
                graph.engine.setAutoSync(!ui.autoSync)
            }
            IconTool(Icons.Filled.GraphicEq, stringResource(R.string.view_waveform), ui.view == DeckView.WAVEFORM) {
                graph.engine.setView(DeckView.WAVEFORM)
            }
            IconTool(Icons.Filled.Album, stringResource(R.string.view_deck), ui.view == DeckView.DECK) {
                graph.engine.setView(DeckView.DECK)
            }
            Text(output.label.ifBlank { stringResource(R.string.output_tablet) }, style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
            Text(midiLabel(midi.link, midi.activeName), style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
            if (settings.keepAwake) {
                Text(stringResource(R.string.awake_short), style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
            }
            IconTool(Icons.Filled.LibraryMusic, stringResource(R.string.library)) { onLibrary(null) }
            IconTool(Icons.AutoMirrored.Filled.FormatListBulleted, stringResource(R.string.playlists)) { onPlaylists() }
            IconTool(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.mode_queue)) { onQueue() }
            IconTool(Icons.Filled.Settings, stringResource(R.string.settings)) { onSettings() }
        }
            MasterControl(ui.mixer.master, ui.masterMeter, graph.engine::setMaster)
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
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeckPane(ui.deckA, ui, Modifier.weight(1f), onLoad = { onLibrary(DeckId.A) })
            MixerPane(ui, Modifier.width(280.dp).fillMaxHeight())
            DeckPane(ui.deckB, ui, Modifier.weight(1f), onLoad = { onLibrary(DeckId.B) })
        }
        Text(statusText(ui), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IconTool(
    icon: ImageVector,
    tooltip: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        if (selected) {
            FilledTonalIconButton(onClick = onClick, enabled = enabled) {
                Icon(icon, contentDescription = tooltip)
            }
        } else {
            IconButton(onClick = onClick, enabled = enabled) {
                Icon(icon, contentDescription = tooltip)
            }
        }
    }
}

@Composable
private fun OverlapStepper(seconds: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconTool(Icons.Filled.Remove, stringResource(R.string.overlap_less), enabled = seconds > 0) { onChange(-1) }
        Text(stringResource(R.string.overlap_seconds, seconds), style = MaterialTheme.typography.labelLarge)
        IconTool(Icons.Filled.Add, stringResource(R.string.overlap_more), enabled = seconds < 30) { onChange(1) }
    }
}

@Composable
private fun DeckPane(deck: DeckUi, ui: EngineUi, modifier: Modifier, onLoad: () -> Unit) {
    val engine = LocalGraph.current.engine
    val title = if (deck.empty) stringResource(R.string.no_track) else deck.title
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(deck.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (ui.view == DeckView.DECK) {
            Text(
                formatClock((deck.durationMs - deck.positionMs).coerceAtLeast(0L)),
                style = MaterialTheme.typography.displaySmall,
            )
            Button(onClick = { engine.toggle(deck.id) }, enabled = !deck.empty, modifier = Modifier.fillMaxWidth()) {
                Text(if (deck.playing || deck.pendingStart) stringResource(R.string.pause) else stringResource(R.string.play))
            }
        }
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(formatClock(deck.positionMs), style = MaterialTheme.typography.labelMedium)
            Text(deck.bpm?.let { stringResource(R.string.bpm_value, it) } ?: "", style = MaterialTheme.typography.labelMedium)
            Text("−${formatClock((deck.durationMs - deck.positionMs).coerceAtLeast(0L))}", style = MaterialTheme.typography.labelMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (ui.view == DeckView.WAVEFORM) {
                Button(onClick = { engine.toggle(deck.id) }, enabled = !deck.empty) {
                    Text(if (deck.playing || deck.pendingStart) stringResource(R.string.pause) else stringResource(R.string.play))
                }
            }
            OutlinedButton(onClick = onLoad) { Text(stringResource(R.string.load)) }
            OutlinedButton(onClick = { engine.sync(deck.id) }, enabled = deck.syncEnabled) { Text(stringResource(R.string.sync)) }
        }
        CuePads(
            cues = deck.cues,
            enabled = !deck.empty,
            onCue = { engine.onCue(deck.id, it, delete = false) },
            onDelete = { engine.onCue(deck.id, it, delete = true) },
        )
        if (ui.view == DeckView.DECK) {
            Slider(
                value = if (deck.durationMs <= 0L) 0f else deck.positionMs.toFloat() / deck.durationMs,
                onValueChange = { engine.seekFraction(deck.id, it) },
                enabled = !deck.empty,
            )
            WaveformView(
                waveform = deck.waveform,
                positionMs = deck.positionMs,
                durationMs = deck.durationMs,
                cues = deck.cues,
                firstBeatMs = deck.firstBeatMs,
                bpm = deck.bpm,
                onSeek = { engine.seekFraction(deck.id, it) },
                modifier = Modifier.fillMaxWidth().height(36.dp),
            )
        } else {
            WaveformView(
                waveform = deck.waveform,
                positionMs = deck.positionMs,
                durationMs = deck.durationMs,
                cues = deck.cues,
                firstBeatMs = deck.firstBeatMs,
                bpm = deck.bpm,
                onSeek = { engine.seekFraction(deck.id, it) },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

@Composable
private fun MixerPane(ui: EngineUi, modifier: Modifier) {
    val engine = LocalGraph.current.engine
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChannelStrip(
                label = "A",
                auto = ui.mixer.gainAutoA,
                gain = ui.displayedGainA,
                hi = ui.mixer.eqHiA,
                mid = ui.mixer.eqMidA,
                low = ui.mixer.eqLowA,
                channel = ui.mixer.channelA,
                meter = ui.meterA,
                onAuto = { engine.setGainAuto(DeckId.A, it) },
                onGain = { engine.setGainKnob(DeckId.A, it) },
                onEq = { band, value -> engine.setEq(DeckId.A, band, value) },
                onChannel = { engine.setChannel(DeckId.A, it, fromUser = true) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            ChannelStrip(
                label = "B",
                auto = ui.mixer.gainAutoB,
                gain = ui.displayedGainB,
                hi = ui.mixer.eqHiB,
                mid = ui.mixer.eqMidB,
                low = ui.mixer.eqLowB,
                channel = ui.mixer.channelB,
                meter = ui.meterB,
                onAuto = { engine.setGainAuto(DeckId.B, it) },
                onGain = { engine.setGainKnob(DeckId.B, it) },
                onEq = { band, value -> engine.setEq(DeckId.B, band, value) },
                onChannel = { engine.setChannel(DeckId.B, it, fromUser = true) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Slider(
            value = ui.mixer.crossfader,
            onValueChange = { engine.setCrossfader(it, fromUser = true) },
        )
    }
}

@Composable
private fun MasterControl(value: Float, meter: Float, onChange: (Float) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.master), style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RotaryKnob(
                value = value,
                onChange = onChange,
                modifier = Modifier.size(64.dp),
            )
            StereoMeter(meter, Modifier.height(64.dp))
        }
    }
}

@Composable
private fun ChannelStrip(
    label: String,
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
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TextButton(onClick = { onAuto(!auto) }) {
            Text(if (auto) stringResource(R.string.gain_auto) else stringResource(R.string.mode_manual))
        }
        StackedKnob(stringResource(R.string.gain), gain, 0f..1f, onGain)
        StackedKnob(stringResource(R.string.eq_hi), hi, -1f..1f) { onEq(EqBand.HI, it) }
        StackedKnob(stringResource(R.string.eq_mid), mid, -1f..1f) { onEq(EqBand.MID, it) }
        StackedKnob(stringResource(R.string.eq_low), low, -1f..1f) { onEq(EqBand.LOW, it) }
        Text(label, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            VerticalFader(channel, onChannel, Modifier.width(36.dp).fillMaxHeight())
            LevelMeter(meter, Modifier.width(12.dp).fillMaxHeight())
        }
    }
}

@Composable
private fun StackedKnob(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        RotaryKnob(
            value = value,
            onChange = onChange,
            valueRange = valueRange,
            modifier = Modifier.size(40.dp),
        )
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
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
    return listOfNotNull(name, next, countdown).joinToString(" · ")
}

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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.CenterVertically))
            ModeButton(stringResource(R.string.mode_manual), ui.mode == PlayMode.MANUAL) { graph.engine.setMode(PlayMode.MANUAL) }
            ModeButton(stringResource(R.string.mode_playlist), ui.mode == PlayMode.PLAYLIST) { graph.engine.setMode(PlayMode.PLAYLIST) }
            ModeButton(stringResource(R.string.mode_queue), ui.mode == PlayMode.QUEUE) { graph.engine.setMode(PlayMode.QUEUE) }
            if (ui.mode != PlayMode.MANUAL) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.auto_mix), style = MaterialTheme.typography.labelMedium)
                    Switch(
                        checked = if (ui.mode == PlayMode.QUEUE) ui.queueAutoMix else ui.playlistAutoMix,
                        onCheckedChange = {
                            if (ui.mode == PlayMode.QUEUE) graph.engine.setQueueAutoMix(it) else graph.engine.setPlaylistAutoMix(it)
                        },
                    )
                }
                OverlapStepper(
                    seconds = if (ui.mode == PlayMode.QUEUE) ui.queueOverlap else ui.playlistOverlap,
                    onChange = { graph.engine.nudgeOverlap(it) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.auto_sync), style = MaterialTheme.typography.labelMedium)
                Switch(checked = ui.autoSync, onCheckedChange = graph.engine::setAutoSync)
            }
            ModeButton(
                if (ui.view == DeckView.WAVEFORM) stringResource(R.string.view_waveform) else stringResource(R.string.view_deck),
                selected = true,
            ) {
                graph.engine.setView(if (ui.view == DeckView.WAVEFORM) DeckView.DECK else DeckView.WAVEFORM)
            }
            Text(output.label.ifBlank { stringResource(R.string.output_tablet) }, style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
            Text(midiLabel(midi.link, midi.activeName), style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
            if (settings.keepAwake) {
                Text(stringResource(R.string.awake_short), style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
            }
            TextButton(onClick = { onLibrary(null) }) { Text(stringResource(R.string.library)) }
            TextButton(onClick = onPlaylists) { Text(stringResource(R.string.playlists)) }
            TextButton(onClick = onQueue) { Text(stringResource(R.string.mode_queue)) }
            TextButton(onClick = onSettings) { Text(stringResource(R.string.settings)) }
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
            MixerPane(ui, Modifier.width(230.dp).fillMaxHeight())
            DeckPane(ui.deckB, ui, Modifier.weight(1f), onLoad = { onLibrary(DeckId.B) })
        }
        Text(statusText(ui), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ModeButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) Button(onClick = onClick) { Text(label) } else OutlinedButton(onClick = onClick) { Text(label) }
}

@Composable
private fun OverlapStepper(seconds: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.overlap), style = MaterialTheme.typography.labelMedium)
        TextButton(onClick = { onChange(-1) }, enabled = seconds > 0) { Text("−") }
        Text(stringResource(R.string.overlap_seconds, seconds))
        TextButton(onClick = { onChange(1) }, enabled = seconds < 30) { Text("+") }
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
                onFlat = { engine.flat(DeckId.A) },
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
                onFlat = { engine.flat(DeckId.B) },
                onChannel = { engine.setChannel(DeckId.B, it, fromUser = true) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Text(stringResource(R.string.crossfader), style = MaterialTheme.typography.labelMedium)
        Slider(
            value = ui.mixer.crossfader,
            onValueChange = { engine.setCrossfader(it, fromUser = true) },
        )
        Text(stringResource(R.string.master), style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = ui.mixer.master,
                onValueChange = engine::setMaster,
                modifier = Modifier.weight(1f),
            )
            LevelMeter(ui.masterMeter, Modifier.height(28.dp))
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
    onFlat: () -> Unit,
    onChannel: (Float) -> Unit,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { onAuto(!auto) }) {
            Text(if (auto) stringResource(R.string.gain_auto) else stringResource(R.string.mode_manual))
        }
        Slider(value = gain, onValueChange = onGain)
        EqSlider(stringResource(R.string.eq_hi), hi) { onEq(EqBand.HI, it) }
        EqSlider(stringResource(R.string.eq_mid), mid) { onEq(EqBand.MID, it) }
        EqSlider(stringResource(R.string.eq_low), low) { onEq(EqBand.LOW, it) }
        TextButton(onClick = onFlat) { Text(stringResource(R.string.eq_flat)) }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            VerticalFader(channel, onChannel, Modifier.weight(1f).fillMaxHeight())
            LevelMeter(meter, Modifier.fillMaxHeight())
        }
    }
}

@Composable
private fun EqSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(32.dp), style = MaterialTheme.typography.labelSmall)
        Slider(value = value, onValueChange = onChange, valueRange = -1f..1f, modifier = Modifier.weight(1f))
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

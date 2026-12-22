package app.weddingcue.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.weddingcue.BuildConfig
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.engine.MixMath
import app.weddingcue.midi.MidiLink
import app.weddingcue.model.CrossfaderCurve
import app.weddingcue.model.DeckPalette
import app.weddingcue.model.KeyNotation
import app.weddingcue.model.OutputKind
import app.weddingcue.model.QuantizeStep
import app.weddingcue.model.PlayheadPlace
import app.weddingcue.model.WaveformStyle
import com.google.android.gms.auth.UserRecoverableAuthException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SettingsTab {
    APPEARANCE,
    AUDIO,
    BEHAVIOR,
    CONNECTION,
    OTHER,
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, focusSection: String? = null, onEngineLab: () -> Unit = {}) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val settings by graph.settings.state.collectAsState()
    val outputFocus = remember { BringIntoViewRequester() }
    val output by graph.outputs.state.collectAsState()
    val midi by graph.midi.state.collectAsState()
    val drive by graph.drive.state.collectAsState()
    var tab by remember {
        mutableStateOf(
            when (focusSection) {
                "output" -> SettingsTab.AUDIO
                else -> SettingsTab.APPEARANCE
            },
        )
    }
    var cacheBytes by remember { mutableLongStateOf(graph.library.cacheBytes()) }
    var freeBytes by remember { mutableLongStateOf(graph.library.freeBytes()) }
    var clearing by remember { mutableStateOf(false) }
    var factoryReset by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var backupWorking by remember { mutableStateOf(false) }
    var confirmAccount by remember { mutableStateOf(false) }
    var confirmDrive by remember { mutableStateOf(false) }
    var confirmTablet by remember { mutableStateOf<Uri?>(null) }
    var pendingBackup by remember { mutableStateOf<(() -> Unit)?>(null) }
    val context = LocalContext.current
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        graph.drive.onSignInResult(result.data)
    }
    val bluetoothPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) graph.midi.searchBluetooth()
    }
    val backupConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val again = pendingBackup
        pendingBackup = null
        if (result.resultCode == Activity.RESULT_OK) again?.invoke()
    }
    val createBackupFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            backupWorking = true
            backupMessage = null
            val saved = runCatching {
                graph.backup.writeToTablet(uri, graph.backup.exportJson())
            }
            backupWorking = false
            backupMessage = context.getString(if (saved.isSuccess) R.string.backup_saved else R.string.backup_failed)
        }
    }
    val openBackupFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirmTablet = uri
    }
    fun runRemote(account: Boolean, restore: Boolean) {
        if (drive.email == null) {
            backupMessage = context.getString(R.string.backup_need_account)
            return
        }
        val attempt = {
            scope.launch {
                backupWorking = true
                backupMessage = null
                val outcome = runCatching {
                    if (restore) {
                        val json = graph.drive.loadBackup(account)
                        if (json == null) error("missing") else graph.backup.restoreJson(json)
                    } else {
                        graph.drive.saveBackup(account, graph.backup.exportJson())
                    }
                }
                backupWorking = false
                outcome.onSuccess {
                    backupMessage = context.getString(if (restore) R.string.backup_restored else R.string.backup_saved)
                }.onFailure { error ->
                    val consent = (error as? UserRecoverableAuthException)?.intent
                    if (consent != null) {
                        pendingBackup = { runRemote(account, restore) }
                        backupConsent.launch(consent)
                    } else if (error.message == "missing") {
                        backupMessage = context.getString(R.string.backup_missing)
                    } else {
                        backupMessage = context.getString(R.string.backup_failed)
                    }
                }
            }
        }
        attempt()
    }
    LaunchedEffect(Unit) { graph.drive.refreshAccount() }
    LaunchedEffect(focusSection, tab) {
        if (focusSection == "output" && tab == SettingsTab.AUDIO) {
            delay(50)
            outputFocus.bringIntoView()
        }
    }
    val language = when (settings.language) {
        "en" -> "en"
        "hu" -> "hu"
        else -> if (java.util.Locale.getDefault().language == "en") "en" else "hu"
    }
    val engineUi by graph.engine.ui.collectAsState()
    ScreenColumn(onBack) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BackTitle(stringResource(R.string.settings), onBack)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsTabButton(stringResource(R.string.settings_tab_appearance), tab == SettingsTab.APPEARANCE) {
                    tab = SettingsTab.APPEARANCE
                }
                SettingsTabButton(stringResource(R.string.settings_tab_audio), tab == SettingsTab.AUDIO) {
                    tab = SettingsTab.AUDIO
                }
                SettingsTabButton(stringResource(R.string.settings_tab_behavior), tab == SettingsTab.BEHAVIOR) {
                    tab = SettingsTab.BEHAVIOR
                }
                SettingsTabButton(stringResource(R.string.settings_tab_connection), tab == SettingsTab.CONNECTION) {
                    tab = SettingsTab.CONNECTION
                }
                SettingsTabButton(stringResource(R.string.settings_tab_other), tab == SettingsTab.OTHER) {
                    tab = SettingsTab.OTHER
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (tab) {
                    SettingsTab.APPEARANCE -> {
                        SettingCard(stringResource(R.string.settings_appearance)) {
                            GroupLabel(stringResource(R.string.language))
                            RowChoice(stringResource(R.string.lang_hu), language == "hu") { graph.settings.setLanguage("hu") }
                            RowChoice(stringResource(R.string.lang_en), language == "en") { graph.settings.setLanguage("en") }
                            GroupLabel(stringResource(R.string.theme))
                            RowChoice(stringResource(R.string.theme_dark), settings.darkTheme) { graph.settings.setDarkTheme(true) }
                            RowChoice(stringResource(R.string.theme_light), !settings.darkTheme) { graph.settings.setDarkTheme(false) }
                            GroupLabel(stringResource(R.string.deck_colors))
                            Text(
                                stringResource(R.string.deck_colors_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            DeckColorRow("A", settings.deckColorA, graph.settings::setDeckColorA)
                            DeckColorRow("B", settings.deckColorB, graph.settings::setDeckColorB)
                            GroupLabel(stringResource(R.string.key_notation))
                            Text(
                                stringResource(R.string.key_notation_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            RowChoice(stringResource(R.string.key_classic), settings.keyNotation == KeyNotation.CLASSIC) {
                                graph.settings.setKeyNotation(KeyNotation.CLASSIC)
                            }
                            RowChoice(stringResource(R.string.key_camelot), settings.keyNotation == KeyNotation.CAMELOT) {
                                graph.settings.setKeyNotation(KeyNotation.CAMELOT)
                            }
                            SwitchRow(stringResource(R.string.keep_awake), settings.keepAwake, graph.settings::setKeepAwake)
                            Text(
                                stringResource(R.string.run_in_background_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            SwitchRow(
                                stringResource(R.string.run_in_background),
                                settings.runInBackground,
                            ) { enabled ->
                                if (enabled) {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (!granted) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                graph.settings.setRunInBackground(enabled)
                            }
                        }
                    }
                    SettingsTab.AUDIO -> {
                        SettingCard(stringResource(R.string.auto_gain_level)) {
                            AutoGainSetting(settings.autoGainDb, graph.engine::setAutoGainDb)
                        }
                        SettingCard(stringResource(R.string.isolator)) {
                            Text(stringResource(R.string.isolator_body))
                            SwitchRow(stringResource(R.string.isolator), settings.isolator, graph.engine::setIsolator)
                        }
                        SettingCard(stringResource(R.string.master_controls_volume)) {
                            Text(stringResource(R.string.master_controls_volume_body))
                            SwitchRow(
                                stringResource(R.string.master_controls_volume),
                                settings.masterControlsSystemVolume,
                                graph.engine::setMasterControlsSystemVolume,
                            )
                        }
                        SettingCard(
                            stringResource(R.string.audio_output),
                            modifier = Modifier.bringIntoViewRequester(outputFocus),
                            highlighted = focusSection == "output",
                        ) {
                            Text(
                                stringResource(R.string.output_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            RowChoice(stringResource(R.string.output_tablet), output.kind == OutputKind.TABLET) {
                                graph.outputs.selectTablet()
                            }
                            output.devices.forEach { device ->
                                RowChoice(
                                    device.name,
                                    output.kind == device.kind && output.deviceId == device.id,
                                ) { graph.outputs.selectDevice(device.id) }
                            }
                            output.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    SettingsTab.BEHAVIOR -> {
                        SettingCard(stringResource(R.string.overlap_time)) {
                            OverlapSetting(stringResource(R.string.mode_playlist), engineUi.playlistOverlap, graph.engine::setPlaylistOverlap)
                            OverlapSetting(stringResource(R.string.mode_queue), engineUi.queueOverlap, graph.engine::setQueueOverlap)
                        }
                        SettingCard(stringResource(R.string.crossfader_curve)) {
                            Text(stringResource(R.string.crossfader_curve_body))
                            RowChoice(
                                stringResource(R.string.crossfader_slow_fade),
                                settings.crossfaderCurve == CrossfaderCurve.SLOW_FADE,
                            ) { graph.engine.setCrossfaderCurve(CrossfaderCurve.SLOW_FADE) }
                            RowChoice(
                                stringResource(R.string.crossfader_slow_cut),
                                settings.crossfaderCurve == CrossfaderCurve.SLOW_CUT,
                            ) { graph.engine.setCrossfaderCurve(CrossfaderCurve.SLOW_CUT) }
                            RowChoice(
                                stringResource(R.string.crossfader_fast_cut),
                                settings.crossfaderCurve == CrossfaderCurve.FAST_CUT,
                            ) { graph.engine.setCrossfaderCurve(CrossfaderCurve.FAST_CUT) }
                            RowChoice(
                                stringResource(R.string.crossfader_transition),
                                settings.crossfaderCurve == CrossfaderCurve.TRANSITION,
                            ) { graph.engine.setCrossfaderCurve(CrossfaderCurve.TRANSITION) }
                        }
                        SettingCard(stringResource(R.string.quantize)) {
                            Text(stringResource(R.string.quantize_body))
                            SwitchRow(stringResource(R.string.quantize), settings.quantize, graph.settings::setQuantize)
                            if (settings.quantize) {
                                RowChoice(
                                    stringResource(R.string.quantize_quarter),
                                    settings.quantizeStep == QuantizeStep.QUARTER,
                                ) { graph.settings.setQuantizeStep(QuantizeStep.QUARTER) }
                                RowChoice(
                                    stringResource(R.string.quantize_half),
                                    settings.quantizeStep == QuantizeStep.HALF,
                                ) { graph.settings.setQuantizeStep(QuantizeStep.HALF) }
                                RowChoice(
                                    stringResource(R.string.quantize_beat),
                                    settings.quantizeStep == QuantizeStep.BEAT,
                                ) { graph.settings.setQuantizeStep(QuantizeStep.BEAT) }
                            }
                        }
                        SettingCard(stringResource(R.string.waveform_style)) {
                            RowChoice(
                                stringResource(R.string.waveform_bands),
                                settings.waveformStyle == WaveformStyle.THREE_BAND,
                                trailing = { WaveformStyleMark(WaveformStyle.THREE_BAND) },
                            ) { graph.settings.setWaveformStyle(WaveformStyle.THREE_BAND) }
                            RowChoice(
                                stringResource(R.string.waveform_rgb),
                                settings.waveformStyle == WaveformStyle.RGB,
                                trailing = { WaveformStyleMark(WaveformStyle.RGB) },
                            ) { graph.settings.setWaveformStyle(WaveformStyle.RGB) }
                        }
                        SettingCard(stringResource(R.string.playhead_place)) {
                            RowChoice(
                                stringResource(R.string.playhead_center),
                                settings.playheadPlace == PlayheadPlace.CENTER,
                            ) { graph.settings.setPlayheadPlace(PlayheadPlace.CENTER) }
                            RowChoice(
                                stringResource(R.string.playhead_top),
                                settings.playheadPlace == PlayheadPlace.TOP,
                            ) { graph.settings.setPlayheadPlace(PlayheadPlace.TOP) }
                        }
                        SettingCard(stringResource(R.string.tempo_reset_on_load)) {
                            SwitchRow(stringResource(R.string.tempo_reset_on_load), settings.resetTempoOnLoad, graph.settings::setResetTempoOnLoad)
                            SwitchRow(stringResource(R.string.tempo_invert_fader), settings.invertTempoFader, graph.settings::setInvertTempoFader)
                            SwitchRow(stringResource(R.string.tempo_glide), settings.glideTempoAfterMix, graph.settings::setGlideTempoAfterMix)
                        }
                        val exportScope = rememberCoroutineScope()
                        val debuggable = (androidx.compose.ui.platform.LocalContext.current.applicationInfo.flags and
                            android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        if (debuggable) {
                            SettingCard(stringResource(R.string.engine_lab)) {
                                Button(onClick = onEngineLab) {
                                    Text(stringResource(R.string.engine_lab))
                                }
                            }
                            SettingCard(stringResource(R.string.export_grids)) {
                                Button(onClick = { exportScope.launch { graph.library.exportGrids() } }) {
                                    Text(stringResource(R.string.export_grids))
                                }
                            }
                            val measureContext = androidx.compose.ui.platform.LocalContext.current
                            val measureStatus = app.weddingcue.engine.TempoProbe.status.collectAsState()
                            SettingCard(stringResource(R.string.tempo_measure)) {
                                Text(measureStatus.value)
                                SwitchRow(
                                    stringResource(R.string.tempo_sonic),
                                    !settings.audioTrackTempo,
                                ) { sonic -> graph.settings.setAudioTrackTempo(!sonic) }
                                Button(onClick = {
                                    app.weddingcue.engine.TempoProbe.launch(measureContext, app.weddingcue.engine.TempoProbe.Job.TEMPO2_SONIC)
                                }) { Text(stringResource(R.string.tempo2_sonic)) }
                                Button(onClick = {
                                    app.weddingcue.engine.TempoProbe.launch(measureContext, app.weddingcue.engine.TempoProbe.Job.TEMPO2_AUDIO_TRACK)
                                }) { Text(stringResource(R.string.tempo2_track)) }
                                Button(onClick = {
                                    app.weddingcue.engine.TempoProbe.launch(measureContext, app.weddingcue.engine.TempoProbe.Job.TEMPO3_VINYL)
                                }) { Text(stringResource(R.string.tempo3_vinyl)) }
                                Button(onClick = {
                                    app.weddingcue.engine.TempoProbe.launch(measureContext, app.weddingcue.engine.TempoProbe.Job.TEMPO3_MASTER)
                                }) { Text(stringResource(R.string.tempo3_mt)) }
                                Button(onClick = {
                                    app.weddingcue.engine.TempoProbe.launch(
                                        measureContext,
                                        app.weddingcue.engine.TempoProbe.Job.TEMPO3_VINYL_AUDIO_TRACK,
                                    )
                                }) { Text(stringResource(R.string.tempo3_vinyl_track)) }
                                Button(onClick = {
                                    app.weddingcue.engine.TempoProbe.launch(
                                        measureContext,
                                        app.weddingcue.engine.TempoProbe.Job.TEMPO3_MASTER_AUDIO_TRACK,
                                    )
                                }) { Text(stringResource(R.string.tempo3_mt_track)) }
                                Button(onClick = {
                                    app.weddingcue.engine.TempoProbe.launch(measureContext, app.weddingcue.engine.TempoProbe.Job.TEMPO5)
                                }) { Text(stringResource(R.string.tempo5_lock)) }
                            }
                        }
                        SettingCard(stringResource(R.string.smart_cue)) {
                            Text(stringResource(R.string.smart_cue_body))
                            SwitchRow(stringResource(R.string.smart_cue), settings.smartCue, graph.settings::setSmartCue)
                        }
                        SettingCard(stringResource(R.string.gate_cue)) {
                            Text(stringResource(R.string.gate_cue_body))
                            SwitchRow(stringResource(R.string.gate_cue), settings.gateCue, graph.settings::setGateCue)
                        }
                        SettingCard(stringResource(R.string.eject_lock)) {
                            Text(stringResource(R.string.eject_lock_body))
                            SwitchRow(stringResource(R.string.eject_lock), settings.ejectLock, graph.settings::setEjectLock)
                        }
                    }
                    SettingsTab.CONNECTION -> {
                        SettingCard(stringResource(R.string.midi)) {
                            val active = midi.activeName ?: stringResource(R.string.midi_none)
                            val link = when (midi.link) {
                                MidiLink.WIRED -> stringResource(R.string.midi_wired)
                                MidiLink.BLUETOOTH -> stringResource(R.string.midi_bluetooth)
                                MidiLink.NONE -> stringResource(R.string.midi_none)
                            }
                            Text(stringResource(R.string.active_controller, active))
                            if (midi.link != MidiLink.NONE) {
                                Text(link, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (midi.wiredName != null && midi.bluetoothName != null) {
                                Text(
                                    stringResource(R.string.midi_wired_priority),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(
                                onClick = {
                                    val connect = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                                    val scan = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN)
                                    if (connect == PackageManager.PERMISSION_GRANTED && scan == PackageManager.PERMISSION_GRANTED) {
                                        graph.midi.searchBluetooth()
                                    } else {
                                        bluetoothPermission.launch(
                                            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.midi_search)) }
                            midi.found.forEach { device ->
                                TextButton(
                                    onClick = { graph.midi.connectBluetooth(device.address) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(device.name) }
                            }
                            midi.bluetoothName?.let { name ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(name, Modifier.weight(1f))
                                    TextButton(onClick = graph.midi::disconnectBluetooth) {
                                        Text(stringResource(R.string.midi_disconnect))
                                    }
                                }
                            }
                        }
                        SettingCard(stringResource(R.string.google_account)) {
                            DriveSetupButton()
                            if (drive.email == null) {
                                Text(stringResource(R.string.not_connected), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                drive.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                Button(
                                    onClick = { signIn.launch(graph.drive.signInIntent()) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.drive_connect)) }
                            } else {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(drive.email ?: "", Modifier.weight(1f))
                                    TextButton(onClick = graph.drive::disconnect) {
                                        Text(stringResource(R.string.drive_disconnect))
                                    }
                                }
                            }
                        }
                    }
                    SettingsTab.OTHER -> {
                        SettingCard(stringResource(R.string.backup_title)) {
                            Text(
                                stringResource(R.string.backup_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { createBackupFile.launch("WeddingCue-backup.json") },
                                enabled = !backupWorking,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.backup_save_tablet)) }
                            OutlinedButton(
                                onClick = { runRemote(account = true, restore = false) },
                                enabled = !backupWorking,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.backup_save_account)) }
                            OutlinedButton(
                                onClick = { runRemote(account = false, restore = false) },
                                enabled = !backupWorking,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.backup_save_drive)) }
                            OutlinedButton(
                                onClick = { openBackupFile.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                enabled = !backupWorking,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.backup_restore_tablet)) }
                            OutlinedButton(
                                onClick = { confirmAccount = true },
                                enabled = !backupWorking,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.backup_restore_account)) }
                            OutlinedButton(
                                onClick = { confirmDrive = true },
                                enabled = !backupWorking,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.backup_restore_drive)) }
                            backupMessage?.let { Text(it) }
                        }
                        SettingCard(stringResource(R.string.storage)) {
                            Text(stringResource(R.string.cache_size) + ": " + formatBytes(cacheBytes))
                            Text(stringResource(R.string.free_space) + ": " + formatBytes(freeBytes))
                            OutlinedButton(onClick = { clearing = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.clear_cache))
                            }
                        }
                        SettingCard(stringResource(R.string.about_title)) {
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.app_version, BuildConfig.VERSION_NAME),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        SettingCard(stringResource(R.string.factory_reset)) {
                            Text(
                                stringResource(R.string.factory_reset_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { factoryReset = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.factory_reset)) }
                        }
                    }
                }
            }
        }
    }
    if (confirmAccount || confirmDrive) {
        ConfirmDialog(
            body = stringResource(R.string.backup_confirm),
            onConfirm = {
                val account = confirmAccount
                confirmAccount = false
                confirmDrive = false
                runRemote(account = account, restore = true)
            },
            onDismiss = {
                confirmAccount = false
                confirmDrive = false
            },
        )
    }
    confirmTablet?.let { uri ->
        ConfirmDialog(
            body = stringResource(R.string.backup_confirm),
            onConfirm = {
                confirmTablet = null
                scope.launch {
                    backupWorking = true
                    backupMessage = null
                    val restored = runCatching { graph.backup.restoreJson(graph.backup.readFromTablet(uri)) }
                    backupWorking = false
                    backupMessage = context.getString(if (restored.isSuccess) R.string.backup_restored else R.string.backup_failed)
                }
            },
            onDismiss = { confirmTablet = null },
        )
    }
    if (clearing) {
        ConfirmDialog(
            body = stringResource(R.string.clear_cache_body),
            onConfirm = {
                scope.launch {
                    graph.library.clearCache()
                    cacheBytes = graph.library.cacheBytes()
                    freeBytes = graph.library.freeBytes()
                    graph.engine.onLibraryChanged()
                }
                clearing = false
            },
            onDismiss = { clearing = false },
        )
    }
    if (factoryReset) {
        ConfirmDialog(
            body = stringResource(R.string.factory_reset_confirm),
            onConfirm = {
                scope.launch {
                    graph.backup.resetToFactory()
                    backupMessage = context.getString(R.string.factory_reset_done)
                }
                factoryReset = false
            },
            onDismiss = { factoryReset = false },
        )
    }
}

@Composable
private fun SettingsTabButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}

@Composable
private fun SettingCard(
    title: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (highlighted) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        })
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(start = 12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun OverlapSetting(label: String, seconds: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton(onClick = { onChange(seconds - 1) }, enabled = seconds > 0) { Text("−") }
        Text(stringResource(R.string.overlap_seconds, seconds), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = { onChange(seconds + 1) }, enabled = seconds < 30) { Text("+") }
    }
}

@Composable
private fun AutoGainSetting(db: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(db - 1) }, enabled = db > MixMath.AUTO_GAIN_DB_MIN) { Text("−") }
        Text(
            stringResource(R.string.auto_gain_db, db),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = { onChange(db + 1) }, enabled = db < MixMath.AUTO_GAIN_DB_MAX) { Text("+") }
    }
}

@Composable
private fun DeckColorRow(label: String, selected: Int, onPick: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, modifier = Modifier.width(20.dp))
        DeckPalette.choices.forEach { argb ->
            val mark = if (argb == selected) {
                Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
            } else {
                Modifier
            }
            Box(
                Modifier
                    .size(28.dp)
                    .then(mark)
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .clickable { onPick(argb) },
            )
        }
    }
}

@Composable
private fun RowChoice(
    label: String,
    selected: Boolean,
    trailing: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun WaveformStyleMark(style: WaveformStyle) {
    Canvas(Modifier.padding(end = 8.dp).size(width = 36.dp, height = 18.dp)) {
        if (style == WaveformStyle.RGB) {
            drawRect(Color(0xFF8A5A2A), size = Size(size.width, size.height))
        } else {
            drawRect(Color(0xFF2070FF), topLeft = Offset(0f, size.height * 0.15f), size = Size(size.width, size.height * 0.7f))
            drawRect(Color(0xFFFF961E), topLeft = Offset(0f, size.height * 0.3f), size = Size(size.width, size.height * 0.4f))
            drawRect(Color(0xFFF5F5F5), topLeft = Offset(0f, size.height * 0.42f), size = Size(size.width, size.height * 0.16f))
        }
    }
}

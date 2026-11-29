package app.weddingcue.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.weddingcue.LocalGraph
import app.weddingcue.R
import app.weddingcue.midi.MidiLink
import app.weddingcue.model.OutputKind
import com.google.android.gms.auth.UserRecoverableAuthException
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val settings by graph.settings.state.collectAsState()
    val output by graph.outputs.state.collectAsState()
    val midi by graph.midi.state.collectAsState()
    val drive by graph.drive.state.collectAsState()
    var cacheBytes by remember { mutableLongStateOf(graph.library.cacheBytes()) }
    var freeBytes by remember { mutableLongStateOf(graph.library.freeBytes()) }
    var clearing by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var backupWorking by remember { mutableStateOf(false) }
    var confirmAccount by remember { mutableStateOf(false) }
    var confirmDrive by remember { mutableStateOf(false) }
    var confirmTablet by remember { mutableStateOf<Uri?>(null) }
    var pendingBackup by remember { mutableStateOf<(() -> Unit)?>(null) }
    val context = LocalContext.current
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
    ScreenColumn(onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium)
            RowChoice(
                stringResource(R.string.lang_hu),
                settings.language == "hu",
            ) { graph.settings.setLanguage("hu") }
            RowChoice(stringResource(R.string.lang_en), settings.language == "en") { graph.settings.setLanguage("en") }
            Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleMedium)
            RowChoice(stringResource(R.string.theme_dark), settings.darkTheme) { graph.settings.setDarkTheme(true) }
            RowChoice(stringResource(R.string.theme_light), !settings.darkTheme) { graph.settings.setDarkTheme(false) }
            RowChoice(stringResource(R.string.keep_awake), settings.keepAwake) { graph.settings.setKeepAwake(!settings.keepAwake) }
            Switch(checked = settings.keepAwake, onCheckedChange = graph.settings::setKeepAwake)
            Text(stringResource(R.string.audio_output), style = MaterialTheme.typography.titleMedium)
            RowChoice(stringResource(R.string.output_tablet), output.kind == OutputKind.TABLET) { graph.outputs.selectTablet() }
            if (output.devices.isEmpty()) {
                Text(stringResource(R.string.connect_usb_prompt))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = false, onClick = null, enabled = false)
                    Text(stringResource(R.string.output_connected))
                }
            } else {
                output.devices.forEach { device ->
                    RowChoice(
                        device.name,
                        output.kind == OutputKind.USB && output.deviceId == device.id,
                    ) { graph.outputs.selectUsb(device.id) }
                }
            }
            Text(stringResource(R.string.bluetooth_not_output))
            output.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(stringResource(R.string.midi), style = MaterialTheme.typography.titleMedium)
            val active = midi.activeName ?: stringResource(R.string.midi_none)
            Text(stringResource(R.string.active_controller, active))
            Text(
                when (midi.link) {
                    MidiLink.WIRED -> stringResource(R.string.midi_wired)
                    MidiLink.BLUETOOTH -> stringResource(R.string.midi_bluetooth)
                    MidiLink.NONE -> stringResource(R.string.midi_none)
                },
            )
            if (midi.wiredName != null && midi.bluetoothName != null) {
                Text(stringResource(R.string.midi_wired_priority))
            }
            Button(onClick = {
                val connect = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                val scan = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN)
                if (connect == PackageManager.PERMISSION_GRANTED && scan == PackageManager.PERMISSION_GRANTED) {
                    graph.midi.searchBluetooth()
                } else {
                    bluetoothPermission.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
                }
            }) { Text(stringResource(R.string.midi_search)) }
            midi.found.forEach { device ->
                TextButton(onClick = { graph.midi.connectBluetooth(device.address) }) { Text(device.name) }
            }
            midi.bluetoothName?.let { name ->
                Text(name)
                TextButton(onClick = graph.midi::disconnectBluetooth) { Text(stringResource(R.string.midi_disconnect)) }
            }
            Text(stringResource(R.string.storage), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.cache_size) + ": " + formatBytes(cacheBytes))
            Text(stringResource(R.string.free_space) + ": " + formatBytes(freeBytes))
            OutlinedButton(onClick = { clearing = true }) { Text(stringResource(R.string.clear_cache)) }
            Text(stringResource(R.string.google_account), style = MaterialTheme.typography.titleMedium)
            DriveSetupButton()
            if (drive.email == null) {
                Text(stringResource(R.string.not_connected))
                Button(onClick = { signIn.launch(graph.drive.signInIntent()) }) { Text(stringResource(R.string.drive_connect)) }
            } else {
                Text(drive.email ?: "")
                TextButton(onClick = graph.drive::disconnect) { Text(stringResource(R.string.drive_disconnect)) }
            }
            Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.backup_body))
            TextButton(onClick = { createBackupFile.launch("WeddingCue-backup.json") }, enabled = !backupWorking) {
                Text(stringResource(R.string.backup_save_tablet))
            }
            TextButton(onClick = { runRemote(account = true, restore = false) }, enabled = !backupWorking) {
                Text(stringResource(R.string.backup_save_account))
            }
            TextButton(onClick = { runRemote(account = false, restore = false) }, enabled = !backupWorking) {
                Text(stringResource(R.string.backup_save_drive))
            }
            TextButton(onClick = { openBackupFile.launch(arrayOf("application/json", "text/plain", "*/*")) }, enabled = !backupWorking) {
                Text(stringResource(R.string.backup_restore_tablet))
            }
            TextButton(onClick = { confirmAccount = true }, enabled = !backupWorking) {
                Text(stringResource(R.string.backup_restore_account))
            }
            TextButton(onClick = { confirmDrive = true }, enabled = !backupWorking) {
                Text(stringResource(R.string.backup_restore_drive))
            }
            backupMessage?.let { Text(it) }
            Text(stringResource(R.string.name_label), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.app_name))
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
}

@Composable
private fun RowChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun Row(modifier: Modifier = Modifier, verticalAlignment: Alignment.Vertical, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Row(modifier, verticalAlignment = verticalAlignment) { content() }
}

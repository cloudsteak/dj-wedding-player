package app.weddingcue.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import app.weddingcue.R
import app.weddingcue.data.SettingsRepository
import app.weddingcue.model.OutputKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class RoutedOutput(val id: Int, val name: String, val kind: OutputKind)

data class OutputState(
    val kind: OutputKind,
    val deviceId: Int,
    val label: String,
    val devices: List<RoutedOutput>,
    val message: String?,
)

class OutputRouter(
    private val context: Context,
    private val settings: SettingsRepository,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val flow = MutableStateFlow(OutputState(OutputKind.TABLET, -1, "", emptyList(), null))
    val state: StateFlow<OutputState> = flow
    var onRoute: ((AudioDeviceInfo?) -> Unit)? = null

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val current = flow.value
            val lost = current.kind != OutputKind.TABLET && removedDevices.any { it.id == current.deviceId }
            if (lost) {
                apply(speaker(), OutputKind.TABLET, -1, context.getString(R.string.output_tablet))
                flow.value = flow.value.copy(
                    devices = listOutputs(),
                    message = context.getString(R.string.output_fell_back),
                )
                settings.setOutput(OutputKind.TABLET, -1)
            } else {
                refresh()
            }
        }
    }

    fun start() {
        audioManager.registerAudioDeviceCallback(callback, handler)
        val saved = settings.snapshot()
        if (!restoreExternal(saved.outputKind, saved.outputDeviceId)) {
            apply(speaker(), OutputKind.TABLET, -1, context.getString(R.string.output_tablet))
        }
    }

    fun dismissMessage() {
        flow.value = flow.value.copy(message = null)
    }

    fun restoreSaved() {
        val saved = settings.snapshot()
        if (!restoreExternal(saved.outputKind, saved.outputDeviceId)) {
            apply(speaker(), OutputKind.TABLET, -1, context.getString(R.string.output_tablet))
        }
    }

    fun selectTablet(): Boolean = route(speaker(), OutputKind.TABLET, -1, context.getString(R.string.output_tablet))

    fun selectDevice(id: Int): Boolean {
        val device = routable().firstOrNull { it.id == id }
        val kind = device?.let { kindOf(it.type) }
        if (device == null || kind == null) {
            flow.value = flow.value.copy(message = context.getString(R.string.output_not_ready))
            return false
        }
        return route(device, kind, id, labelFor(device, kind))
    }

    fun refreshLabels() {
        val current = flow.value
        val label = if (current.kind == OutputKind.TABLET) {
            context.getString(R.string.output_tablet)
        } else {
            current.label
        }
        flow.value = current.copy(label = label, devices = listOutputs())
    }

    private fun restoreExternal(kind: OutputKind, id: Int): Boolean {
        if (kind == OutputKind.TABLET) return false
        val match = routable().firstOrNull { it.id == id } ?: return false
        val actual = kindOf(match.type) ?: return false
        apply(match, actual, match.id, labelFor(match, actual))
        return true
    }

    private fun route(device: AudioDeviceInfo?, kind: OutputKind, id: Int, label: String): Boolean {
        if (device == null) {
            flow.value = flow.value.copy(message = context.getString(R.string.output_not_ready))
            return false
        }
        apply(device, kind, id, label)
        settings.setOutput(kind, id)
        return true
    }

    private fun apply(device: AudioDeviceInfo?, kind: OutputKind, id: Int, label: String) {
        onRoute?.invoke(device)
        flow.value = OutputState(kind, id, label, listOutputs(), flow.value.message)
    }

    private fun refresh() {
        val devices = listOutputs()
        val saved = settings.snapshot()
        if (saved.outputKind != OutputKind.TABLET) {
            val match = routable().firstOrNull { it.id == saved.outputDeviceId }
            val kind = match?.let { kindOf(it.type) }
            if (match != null && kind != null && flow.value.deviceId != match.id) {
                apply(match, kind, match.id, labelFor(match, kind))
                return
            }
        }
        flow.value = flow.value.copy(devices = devices)
    }

    private fun listOutputs(): List<RoutedOutput> =
        routable().mapNotNull { device ->
            val kind = kindOf(device.type) ?: return@mapNotNull null
            RoutedOutput(device.id, labelFor(device, kind), kind)
        }

    private fun routable(): List<AudioDeviceInfo> =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { device ->
            device.isSink && kindOf(device.type) != null
        }

    private fun speaker(): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.isSink && it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }

    private fun labelFor(device: AudioDeviceInfo, kind: OutputKind): String {
        val type = context.getString(
            when (kind) {
                OutputKind.JACK -> R.string.output_jack
                OutputKind.BLUETOOTH -> R.string.output_bluetooth
                OutputKind.USB_C -> R.string.output_usbc
                else -> R.string.output_usb
            },
        )
        val product = runCatching { device.productName?.toString()?.takeIf { it.isNotBlank() } }.getOrNull()
        return if (product == null) type else "$type · $product"
    }

    private fun kindOf(type: Int): OutputKind? = when (type) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        -> OutputKind.JACK
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        -> OutputKind.BLUETOOTH
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        -> OutputKind.USB
        AudioDeviceInfo.TYPE_USB_HEADSET,
        -> OutputKind.USB_C
        else -> null
    }
}

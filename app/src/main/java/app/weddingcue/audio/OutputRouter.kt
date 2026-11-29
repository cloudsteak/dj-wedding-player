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

data class UsbOutput(val id: Int, val name: String)

data class OutputState(
    val kind: OutputKind,
    val deviceId: Int,
    val label: String,
    val devices: List<UsbOutput>,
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
            refresh(announceDisconnect = false)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val current = flow.value
            val lost = current.kind == OutputKind.USB && removedDevices.any { it.id == current.deviceId }
            if (lost) {
                apply(speaker(), OutputKind.TABLET, -1, context.getString(R.string.output_tablet))
                flow.value = flow.value.copy(
                    devices = listUsb(),
                    message = context.getString(R.string.output_fell_back),
                )
                settings.setOutput(OutputKind.TABLET, -1)
            } else {
                refresh(announceDisconnect = false)
            }
        }
    }

    fun start() {
        audioManager.registerAudioDeviceCallback(callback, handler)
        val saved = settings.snapshot()
        if (saved.outputKind == OutputKind.USB) {
            val match = usbHardware().firstOrNull { it.id == saved.outputDeviceId }
            if (match != null) {
                apply(match, OutputKind.USB, match.id, match.productName?.toString() ?: context.getString(R.string.output_connected))
                return
            }
        }
        apply(speaker(), OutputKind.TABLET, -1, context.getString(R.string.output_tablet))
    }

    fun dismissMessage() {
        flow.value = flow.value.copy(message = null)
    }

    fun restoreSaved() {
        val saved = settings.snapshot()
        if (saved.outputKind == OutputKind.USB) {
            val match = usbHardware().firstOrNull { it.id == saved.outputDeviceId }
            if (match != null) {
                val name = match.productName?.toString() ?: context.getString(R.string.output_connected)
                apply(match, OutputKind.USB, match.id, name)
                return
            }
        }
        apply(speaker(), OutputKind.TABLET, -1, context.getString(R.string.output_tablet))
    }

    fun selectTablet(): Boolean = route(speaker(), OutputKind.TABLET, -1, context.getString(R.string.output_tablet))

    fun selectUsb(id: Int): Boolean {
        val device = usbHardware().firstOrNull { it.id == id }
        if (device == null) {
            flow.value = flow.value.copy(message = context.getString(R.string.output_not_ready))
            return false
        }
        val name = device.productName?.toString() ?: context.getString(R.string.output_connected)
        return route(device, OutputKind.USB, id, name)
    }

    fun refreshLabels() {
        val current = flow.value
        val label = if (current.kind == OutputKind.TABLET) {
            context.getString(R.string.output_tablet)
        } else {
            current.label
        }
        flow.value = current.copy(label = label, devices = listUsb())
    }

    private fun route(device: AudioDeviceInfo?, kind: OutputKind, id: Int, label: String): Boolean {
        if (device == null && kind == OutputKind.USB) {
            flow.value = flow.value.copy(message = context.getString(R.string.output_not_ready))
            return false
        }
        if (device == null && kind == OutputKind.TABLET) {
            flow.value = flow.value.copy(message = context.getString(R.string.output_not_ready))
            return false
        }
        apply(device, kind, id, label)
        settings.setOutput(kind, id)
        return true
    }

    private fun apply(device: AudioDeviceInfo?, kind: OutputKind, id: Int, label: String) {
        onRoute?.invoke(device)
        flow.value = OutputState(kind, id, label, listUsb(), flow.value.message)
    }

    private fun refresh(announceDisconnect: Boolean) {
        val devices = listUsb()
        val saved = settings.snapshot()
        if (saved.outputKind == OutputKind.USB) {
            val match = usbHardware().firstOrNull { it.id == saved.outputDeviceId }
            if (match != null && flow.value.deviceId != match.id) {
                val name = match.productName?.toString() ?: context.getString(R.string.output_connected)
                apply(match, OutputKind.USB, match.id, name)
                return
            }
        }
        flow.value = flow.value.copy(devices = devices)
        if (announceDisconnect) {
            flow.value = flow.value.copy(message = context.getString(R.string.output_fell_back))
        }
    }

    private fun listUsb(): List<UsbOutput> =
        usbHardware().map { UsbOutput(it.id, it.productName?.toString() ?: context.getString(R.string.output_connected)) }

    private fun usbHardware(): List<AudioDeviceInfo> =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { device ->
            device.isSink && device.type in USB_TYPES
        }

    private fun speaker(): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.isSink && it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }

    companion object {
        private val USB_TYPES = setOf(
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
        )
    }
}

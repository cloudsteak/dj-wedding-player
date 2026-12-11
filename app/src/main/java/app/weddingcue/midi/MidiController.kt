package app.weddingcue.midi

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import app.weddingcue.engine.AudioEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class MidiLink {
    NONE,
    WIRED,
    BLUETOOTH,
}

data class BtDevice(val address: String, val name: String)

data class MidiState(
    val link: MidiLink,
    val activeName: String?,
    val wiredName: String?,
    val bluetoothName: String?,
    val found: List<BtDevice>,
    val scanning: Boolean,
)

class MidiController(
    private val context: Context,
    private val engine: AudioEngine,
) {
    private val main = Handler(Looper.getMainLooper())
    private val midiManager = context.getSystemService(MidiManager::class.java)
    private val decoder = Flx2Decoder()
    private val flow = MutableStateFlow(MidiState(MidiLink.NONE, null, null, null, emptyList(), false))
    val state: StateFlow<MidiState> = flow

    private val openWired = LinkedHashMap<Int, MidiDevice>()
    private var bluetooth: MidiDevice? = null
    private var bluetoothInfoName: String? = null

    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            if (device.type == MidiDeviceInfo.TYPE_USB) openUsb(device)
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            openWired.remove(device.id)?.close()
            if (bluetooth?.info?.id == device.id) {
                bluetooth = null
                bluetoothInfoName = null
            }
            publish()
        }
    }

    private val discovery = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_FOUND) return
            val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            addFound(device)
        }
    }

    fun start() {
        if (midiManager == null) return
        midiManager.registerDeviceCallback(deviceCallback, main)
        for (info in midiManager.devices) {
            if (info.type == MidiDeviceInfo.TYPE_USB) openUsb(info)
        }
        context.registerReceiver(discovery, IntentFilter(BluetoothDevice.ACTION_FOUND), Context.RECEIVER_NOT_EXPORTED)
    }

    @SuppressLint("MissingPermission")
    fun searchBluetooth() {
        if (!canUseBluetooth()) return
        val adapter = bluetoothAdapter() ?: return
        val found = adapter.bondedDevices.orEmpty().mapNotNull { device ->
            val name = runCatching { device.name }.getOrNull() ?: return@mapNotNull null
            BtDevice(device.address, name)
        }
        flow.value = flow.value.copy(found = found, scanning = true)
        runCatching { adapter.startDiscovery() }
    }

    @SuppressLint("MissingPermission")
    fun stopSearch() {
        if (!canUseBluetooth()) return
        runCatching { bluetoothAdapter()?.cancelDiscovery() }
        flow.value = flow.value.copy(scanning = false)
    }

    @SuppressLint("MissingPermission")
    fun connectBluetooth(address: String) {
        if (!canUseBluetooth()) return
        val adapter = bluetoothAdapter() ?: return
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return
        val manager = midiManager ?: return
        runCatching { adapter.cancelDiscovery() }
        manager.openBluetoothDevice(device, { opened ->
            bluetooth?.close()
            bluetooth = opened
            bluetoothInfoName = runCatching { device.name }.getOrNull() ?: address
            attach(opened, bluetooth = true)
            publish()
        }, main)
    }

    fun disconnectBluetooth() {
        bluetooth?.close()
        bluetooth = null
        bluetoothInfoName = null
        publish()
    }

    private fun openUsb(info: MidiDeviceInfo) {
        val manager = midiManager ?: return
        if (info.ports.none { it.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }) return
        manager.openDevice(info, { opened ->
            openWired[info.id] = opened
            attach(opened, bluetooth = false)
            publish()
        }, main)
    }

    private fun attach(device: MidiDevice, bluetooth: Boolean) {
        val portIndex = device.info.ports.indexOfFirst { it.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }
        if (portIndex < 0) return
        val port = device.openOutputPort(portIndex) ?: return
        port.connect(object : MidiReceiver() {
            override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
                if (bluetooth && openWired.isNotEmpty()) return
                dispatch(msg, offset, count)
            }
        })
    }

    private fun dispatch(msg: ByteArray, offset: Int, count: Int) {
        var index = offset
        val end = offset + count
        while (index + 2 < end) {
            val status = msg[index].toInt() and 0xFF
            if (status < 0x80) {
                index++
                continue
            }
            val command = status and 0xF0
            if (command == 0xF0) {
                index++
                continue
            }
            val data1 = msg[index + 1].toInt() and 0x7F
            val data2 = msg[index + 2].toInt() and 0x7F
            val actions = decoder.decode(status, data1, data2)
            if (actions.isNotEmpty()) {
                main.post { actions.forEach { apply(it) } }
            }
            if (actions.any { it is MidiAction.Tempo } || (data1 == 0x00 && (status and 0xF0) == 0xB0)) {
                main.postDelayed({
                    decoder.expireTempo().forEach { apply(it) }
                }, 20L)
            }
            index += 3
        }
    }

    private fun apply(action: MidiAction) {
        when (action) {
            is MidiAction.PlayPause -> engine.toggle(action.deck)
            is MidiAction.Cue -> engine.onCue(action.deck, action.slot, delete = action.shift)
            is MidiAction.TransportCue -> if (action.down) engine.cueDown(action.deck) else engine.cueUp(action.deck)
            is MidiAction.Sync -> engine.sync(action.deck)
            is MidiAction.Seek -> engine.jog(action.deck, action.steps)
            is MidiAction.Jog -> engine.jog(action.deck, action.steps)
            is MidiAction.Tempo -> {
                engine.offerFader(action.deck, action.normalized)
            }
            is MidiAction.Eq -> engine.setEq(action.deck, action.band, action.value)
            is MidiAction.Channel -> engine.setChannel(action.deck, action.value, fromUser = true)
            is MidiAction.Crossfader -> engine.setCrossfader(action.value, fromUser = true)
            is MidiAction.Gain -> engine.setGainKnob(action.deck, action.value)
        }
    }

    private fun publish() {
        val wiredName = openWired.values.firstOrNull()?.let { deviceName(it.info) }
        val link = when {
            wiredName != null -> MidiLink.WIRED
            bluetooth != null -> MidiLink.BLUETOOTH
            else -> MidiLink.NONE
        }
        val active = when (link) {
            MidiLink.WIRED -> wiredName
            MidiLink.BLUETOOTH -> bluetoothInfoName
            MidiLink.NONE -> null
        }
        flow.value = flow.value.copy(
            link = link,
            activeName = active,
            wiredName = wiredName,
            bluetoothName = bluetoothInfoName,
        )
    }

    @SuppressLint("MissingPermission")
    private fun addFound(device: BluetoothDevice) {
        if (!canUseBluetooth()) return
        val name = runCatching { device.name }.getOrNull() ?: return
        val item = BtDevice(device.address, name)
        val found = flow.value.found.filterNot { it.address == item.address } + item
        flow.value = flow.value.copy(found = found)
    }

    private fun deviceName(info: MidiDeviceInfo): String {
        val props = info.properties
        return props.getString(MidiDeviceInfo.PROPERTY_PRODUCT)
            ?: props.getString(MidiDeviceInfo.PROPERTY_NAME)
            ?: "MIDI"
    }

    private fun bluetoothAdapter(): BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    private fun canUseBluetooth(): Boolean {
        val connect = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        val scan = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN)
        return connect == PackageManager.PERMISSION_GRANTED && scan == PackageManager.PERMISSION_GRANTED
    }
}

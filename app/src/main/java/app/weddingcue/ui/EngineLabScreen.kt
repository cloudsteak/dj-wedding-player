package app.weddingcue.ui

import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.weddingcue.LocalGraph
import app.weddingcue.engine.DjEngine
import app.weddingcue.engine.EngineTrackAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

private const val TAG = "EngineLab"

private data class DeckLabState(
    val title: String = "—",
    val loaded: Boolean = false,
    val playing: Boolean = false,
    val rate: Float = 1f,
    val keylock: Boolean = true,
    val synced: Boolean = false,
    val bpm: Float = 0f,
    val key: Int = -1,
    val beatOffset: Float = 0f,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val eqLow: Float = 0f,
    val eqMid: Float = 0f,
    val eqHigh: Float = 0f,
    val filter: Float = 0f,
    val loopBars: Float = 0f,
    val access: String = "",
    val error: String = "",
)

@Composable
fun EngineLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val access = remember { EngineTrackAccess(context.applicationContext) }
    val engine = remember { DjEngine() }
    val opened = remember { arrayOfNulls<EngineTrackAccess.OpenedTrack>(2) }
    var started by remember { mutableStateOf(false) }
    var startError by remember { mutableStateOf("") }
    var xfader by remember { mutableFloatStateOf(0.5f) }
    val decksState = remember { mutableStateOf(listOf(DeckLabState(), DeckLabState())) }
    var decks by decksState
    var streamLine by remember { mutableStateOf("stream: —") }
    var pendingDeck by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        graph.engine.suspendOutput()
        started = engine.start()
        if (!started) {
            startError = engine.lastError().ifBlank { "dj_start failed" }
            Log.e(TAG, startError)
        } else {
            engine.setXfader(0.5f)
            engine.setMaster(1f)
            engine.setKeylock(0, true)
            engine.setKeylock(1, true)
            logDeviceAndStream(engine)
        }
        onDispose {
            engine.play(0, false)
            engine.play(1, false)
            engine.unload(0)
            engine.unload(1)
            opened[0]?.close()
            opened[1]?.close()
            opened[0] = null
            opened[1] = null
            engine.close()
            graph.engine.resumeOutput()
        }
    }

    fun updateDeck(index: Int, transform: (DeckLabState) -> DeckLabState) {
        decksState.value = decksState.value.toMutableList().also { it[index] = transform(it[index]) }
    }

    fun applySlaveTempo(slave: Int) {
        val master = 1 - slave
        val slaveBpm = engine.getBpm(slave).let { if (it <= 0f) 1f else it }
        val masterBpm = engine.getBpm(master)
        val masterRate = decksState.value[master].rate
        val rate = (masterBpm * masterRate / slaveBpm).coerceIn(0.5f, 2.0f)
        engine.setRate(slave, rate)
        updateDeck(slave) { it.copy(rate = rate, synced = true) }
        updateDeck(master) { it.copy(synced = false) }
    }

    fun loadDeck(deck: Int, uri: Uri) {
        scope.launch {
            updateDeck(deck) { it.copy(error = "Loading…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    var track = access.open(uri)
                    var reason = engine.checkPlayable(track.path)
                    if (reason.isNotEmpty() && track.usedFdPath) {
                        track.close()
                        track = access.copyToCache(uri)
                        reason = engine.checkPlayable(track.path)
                    }
                    if (reason.isNotEmpty()) {
                        track.close()
                        error(reason)
                    }
                    var ok = engine.load(deck, track.path)
                    if (!ok && track.usedFdPath) {
                        Log.w(TAG, "fd path failed for deck $deck: ${engine.lastError()}; copying to cache")
                        track.close()
                        track = access.copyToCache(uri)
                        ok = engine.load(deck, track.path)
                    }
                    if (!ok) {
                        val err = engine.lastError().ifBlank { "dj_load failed" }
                        track.close()
                        error(err)
                    }
                    opened[deck]?.close()
                    opened[deck] = null
                    track
                }
            }
            result.onSuccess { track ->
                opened[deck] = track
                engine.setRate(deck, 1f)
                engine.setKeylock(deck, decksState.value[deck].keylock)
                engine.setEq(deck, decksState.value[deck].eqLow, decksState.value[deck].eqMid, decksState.value[deck].eqHigh)
                engine.setFilter(deck, decksState.value[deck].filter)
                engine.setFader(deck, 1f)
                updateDeck(deck) {
                    it.copy(
                        title = track.displayName,
                        loaded = true,
                        playing = false,
                        rate = 1f,
                        synced = false,
                        access = if (track.usedFdPath) "fd" else "cache/file",
                        error = "",
                    )
                }
                Log.i(TAG, "loaded deck $deck ${track.displayName} via ${if (track.usedFdPath) "fd" else "file"}")
            }.onFailure { err ->
                updateDeck(deck) {
                    it.copy(loaded = engine.loaded(deck), error = err.message ?: "load failed")
                }
                Log.e(TAG, "load deck $deck failed", err)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadDeck(pendingDeck, uri)
    }

    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        while (isActive) {
            val current = decksState.value
            val next = current.mapIndexed { index, state ->
                if (!engine.loaded(index)) {
                    state.copy(loaded = false, playing = false)
                } else {
                    state.copy(
                        loaded = true,
                        playing = engine.playing(index),
                        bpm = engine.getBpm(index),
                        key = engine.getKey(index),
                        beatOffset = engine.getBeatOffset(index),
                        position = engine.position(index),
                        duration = engine.duration(index),
                    )
                }
            }
            decks = next
            if (next[0].synced) applySlaveTempo(0)
            if (next[1].synced) applySlaveTempo(1)
            val info = engine.streamInfo()
            streamLine = if (info.available) {
                "Oboe sr=${info.sampleRate} burst=${info.framesPerBurst} perf=${info.performanceLabel()} share=${info.sharingLabel()} mmap=${if (info.mmap) "yes" else "no"} xruns=${info.xrunCount}"
            } else {
                "Oboe stream: unavailable"
            }
            delay(200)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BackTitle("Engine Lab", onBack)
        Text("MODEL ${Build.MODEL}  HARDWARE ${Build.HARDWARE}", style = MaterialTheme.typography.bodyMedium)
        Text(streamLine, style = MaterialTheme.typography.bodySmall)
        if (startError.isNotBlank()) {
            Text(startError, color = MaterialTheme.colorScheme.error)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DeckLabPane(
                label = "A",
                state = decks[0],
                modifier = Modifier.weight(1f),
                onLoad = {
                    pendingDeck = 0
                    picker.launch(arrayOf("audio/*"))
                },
                onPlay = {
                    val playing = !engine.playing(0)
                    engine.play(0, playing)
                    updateDeck(0) { it.copy(playing = playing) }
                },
                onCue = {
                    if (engine.playing(0)) {
                        engine.jumpCue(0)
                        engine.play(0, false)
                    } else {
                        engine.setCue(0)
                    }
                },
                onRate = { rate ->
                    engine.setRate(0, rate)
                    updateDeck(0) { it.copy(rate = rate, synced = false) }
                    if (decks[1].synced) applySlaveTempo(1)
                },
                onKeylock = { on ->
                    engine.setKeylock(0, on)
                    updateDeck(0) { it.copy(keylock = on) }
                },
                onSync = { applySlaveTempo(0) },
                onEq = { low, mid, high ->
                    engine.setEq(0, low, mid, high)
                    updateDeck(0) { it.copy(eqLow = low, eqMid = mid, eqHigh = high) }
                },
                onFilter = { amount ->
                    engine.setFilter(0, amount)
                    updateDeck(0) { it.copy(filter = amount) }
                },
                onLoop = { bars ->
                    val enable = decks[0].loopBars != bars
                    engine.setLoop(0, enable, bars)
                    updateDeck(0) { it.copy(loopBars = if (enable) bars else 0f) }
                },
                onBeatJump = { beats -> engine.beatJump(0, beats) },
                onNudge = { seconds -> engine.nudgeGrid(0, seconds) },
            )
            DeckLabPane(
                label = "B",
                state = decks[1],
                modifier = Modifier.weight(1f),
                onLoad = {
                    pendingDeck = 1
                    picker.launch(arrayOf("audio/*"))
                },
                onPlay = {
                    val playing = !engine.playing(1)
                    engine.play(1, playing)
                    updateDeck(1) { it.copy(playing = playing) }
                },
                onCue = {
                    if (engine.playing(1)) {
                        engine.jumpCue(1)
                        engine.play(1, false)
                    } else {
                        engine.setCue(1)
                    }
                },
                onRate = { rate ->
                    engine.setRate(1, rate)
                    updateDeck(1) { it.copy(rate = rate, synced = false) }
                    if (decks[0].synced) applySlaveTempo(0)
                },
                onKeylock = { on ->
                    engine.setKeylock(1, on)
                    updateDeck(1) { it.copy(keylock = on) }
                },
                onSync = { applySlaveTempo(1) },
                onEq = { low, mid, high ->
                    engine.setEq(1, low, mid, high)
                    updateDeck(1) { it.copy(eqLow = low, eqMid = mid, eqHigh = high) }
                },
                onFilter = { amount ->
                    engine.setFilter(1, amount)
                    updateDeck(1) { it.copy(filter = amount) }
                },
                onLoop = { bars ->
                    val enable = decks[1].loopBars != bars
                    engine.setLoop(1, enable, bars)
                    updateDeck(1) { it.copy(loopBars = if (enable) bars else 0f) }
                },
                onBeatJump = { beats -> engine.beatJump(1, beats) },
                onNudge = { seconds -> engine.nudgeGrid(1, seconds) },
            )
        }
        Text("Crossfader")
        Slider(
            value = xfader,
            onValueChange = {
                xfader = it
                engine.setXfader(it)
            },
            valueRange = 0f..1f,
        )
    }
}

@Composable
private fun DeckLabPane(
    label: String,
    state: DeckLabState,
    modifier: Modifier,
    onLoad: () -> Unit,
    onPlay: () -> Unit,
    onCue: () -> Unit,
    onRate: (Float) -> Unit,
    onKeylock: (Boolean) -> Unit,
    onSync: () -> Unit,
    onEq: (Float, Float, Float) -> Unit,
    onFilter: (Float) -> Unit,
    onLoop: (Float) -> Unit,
    onBeatJump: (Int) -> Unit,
    onNudge: (Float) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Deck $label", style = MaterialTheme.typography.titleMedium)
        Text(state.title, style = MaterialTheme.typography.bodySmall)
        if (state.access.isNotBlank()) {
            Text("access ${state.access}", style = MaterialTheme.typography.bodySmall)
        }
        if (state.error.isNotBlank()) {
            Text(state.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        val progress = if (state.duration > 0.0) (state.position / state.duration).toFloat().coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Text(
            "BPM ${"%.2f".format(state.bpm)}  key ${formatEngineKey(state.key)}  offset ${"%.3f".format(state.beatOffset)}s",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "pos ${formatSeconds(state.position)} / ${formatSeconds(state.duration)}  rate ${"%.3f".format(state.rate)}",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = onLoad) { Text("Load") }
            Button(onClick = onPlay, enabled = state.loaded) { Text(if (state.playing) "Pause" else "Play") }
            OutlinedButton(onClick = onCue, enabled = state.loaded) { Text("Cue") }
            Button(onClick = onSync, enabled = state.loaded) { Text(if (state.synced) "SYNC*" else "SYNC") }
        }
        Text("Rate")
        Slider(value = state.rate, onValueChange = onRate, valueRange = 0.5f..2.0f, enabled = state.loaded)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Keylock")
            Switch(checked = state.keylock, onCheckedChange = onKeylock, enabled = state.loaded)
        }
        EqSlider("Low", state.eqLow) { onEq(it, state.eqMid, state.eqHigh) }
        EqSlider("Mid", state.eqMid) { onEq(state.eqLow, it, state.eqHigh) }
        EqSlider("High", state.eqHigh) { onEq(state.eqLow, state.eqMid, it) }
        Text("Filter ${"%.2f".format(state.filter)}")
        Slider(value = state.filter, onValueChange = onFilter, valueRange = -1f..1f, enabled = state.loaded)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(1f, 2f, 4f, 8f).forEach { bars ->
                val selected = state.loopBars == bars
                if (selected) {
                    Button(onClick = { onLoop(bars) }, enabled = state.loaded) { Text("${bars.toInt()}") }
                } else {
                    OutlinedButton(onClick = { onLoop(bars) }, enabled = state.loaded) { Text("${bars.toInt()}") }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { onBeatJump(-4) }, enabled = state.loaded) { Text("−4") }
            OutlinedButton(onClick = { onBeatJump(4) }, enabled = state.loaded) { Text("+4") }
            OutlinedButton(onClick = { onNudge(-0.01f) }, enabled = state.loaded) { Text("Grid −") }
            OutlinedButton(onClick = { onNudge(0.01f) }, enabled = state.loaded) { Text("Grid +") }
        }
    }
}

@Composable
private fun EqSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Text("$label ${"%.1f".format(value)} dB")
    Slider(value = value, onValueChange = onChange, valueRange = -26f..6f)
}

private fun formatSeconds(value: Double): String {
    val total = max(0, value.toInt())
    return "%d:%02d".format(total / 60, total % 60)
}

private fun formatEngineKey(key: Int): String {
    val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    return when (key) {
        in 0..11 -> names[key]
        in 12..23 -> names[key - 12] + "m"
        else -> "—"
    }
}

private fun logDeviceAndStream(engine: DjEngine) {
    val info = engine.streamInfo()
    Log.i(
        TAG,
        "MODEL=${Build.MODEL} HARDWARE=${Build.HARDWARE} sr=${info.sampleRate} burst=${info.framesPerBurst} " +
            "perf=${info.performanceLabel()} share=${info.sharingLabel()} mmap=${info.mmap} xruns=${info.xrunCount}",
    )
}

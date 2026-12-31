package app.weddingcue.engine

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import app.weddingcue.R
import app.weddingcue.data.AppDatabase
import app.weddingcue.data.LibraryRepository
import app.weddingcue.data.LoadGate
import app.weddingcue.data.TrackLoadGate
import app.weddingcue.data.PlaylistRepository
import app.weddingcue.data.ResolvedEntry
import app.weddingcue.data.SettingsRepository
import app.weddingcue.data.WaveformStore
import app.weddingcue.model.CrossfaderCurve
import app.weddingcue.model.DeckId
import app.weddingcue.model.DeckView
import app.weddingcue.model.EqBand
import app.weddingcue.model.MixerState
import app.weddingcue.model.PlayMode
import app.weddingcue.model.Waveform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class AudioEngine(
    private val app: Application,
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val lists: PlaylistRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val audioManager = app.getSystemService(AudioManager::class.java)
    private val listeners = CopyOnWriteArrayList<(EngineUi) -> Unit>()
    private val uiFlow = MutableStateFlow(emptyUi())
    val ui: StateFlow<EngineUi> = uiFlow
    private val loadPlaceFlow = MutableStateFlow<LoadPlace?>(null)
    val loadPlace: StateFlow<LoadPlace?> = loadPlaceFlow

    private val nativeHost = NativeEngineHost(app)
    private val deckA = DeckPlayer(
        nativeHost, DeckId.A, handler, { onDeckEnded(DeckId.A) }, { onDeckError(DeckId.A) },
    )
    private val deckB = DeckPlayer(
        nativeHost, DeckId.B, handler, { onDeckEnded(DeckId.B) }, { onDeckError(DeckId.B) },
    )
    private var cueHoldA: Job? = null
    private var cueHoldB: Job? = null
    private var gridA: Runnable? = null
    private var gridB: Runnable? = null

    private var mixer: MixerState = settings.snapshot().mixer
    private var mode: PlayMode = PlayMode.MANUAL
    private var view: DeckView = DeckView.WAVEFORM
    private var playlistAutoMix: Boolean = settings.snapshot().playlistAutoMix
    private var queueAutoMix: Boolean = settings.snapshot().queueAutoMix
    private var playlistLoop: Boolean = settings.snapshot().playlistLoop
    private var playlistOverlap: Int = settings.snapshot().playlistOverlap
    private var queueOverlap: Int = settings.snapshot().queueOverlap
    private var autoSync: Boolean = settings.snapshot().autoSync
    private var autoGainDb: Int = settings.snapshot().autoGainDb
    private var banner: String? = null
    private var sequence: List<Seq> = emptyList()
    private var sequenceKind: PlayMode = PlayMode.MANUAL
    private var cursor: Int = -1
    private var program: DeckId = DeckId.A
    private var armed: Int? = null
    private var activePlaylistId: String? = null
    private var activePlaylistName: String? = null
    private var transition: MixTransition? = null
    private var ticking = false
    private var lastStreamLogMs = 0L
    private var emergencyToldA = false
    private var emergencyToldB = false
    private var handlingEnd = false
    private var serviceNeeded = false
    private var writingSystemVolume = false
    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != VOLUME_CHANGED_ACTION) return
            if (intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1) != AudioManager.STREAM_MUSIC) return
            if (!settings.snapshot().masterControlsSystemVolume || writingSystemVolume) return
            val fraction = systemVolumeFraction()
            if (abs(fraction - mixer.master) < 0.005f) return
            mixer = mixer.copy(master = fraction)
            persistMixer()
            applyVolumes()
            publish()
        }
    }
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS) {
                pause(DeckId.A)
                pause(DeckId.B)
            }
        }
        .build()

    private val tick = object : Runnable {
        override fun run() {
            if (!isActive()) {
                ticking = false
                return
            }
            onTick()
            noteEmergencyLoops()
            handler.postDelayed(this, 50L)
        }
    }

    init {
        deckA.onPlayingChanged = {
            ensureTick()
            publish()
        }
        deckB.onPlayingChanged = {
            ensureTick()
            publish()
        }
        deckA.onLoaded = { applySuccessfulLoad(DeckId.A) }
        deckB.onLoaded = { applySuccessfulLoad(DeckId.B) }
        val saved = settings.snapshot()
        deckA.tempo = deckA.tempo.copy(range = saved.tempoRangeA, masterTempo = saved.masterTempoA)
        deckB.tempo = deckB.tempo.copy(range = saved.tempoRangeB, masterTempo = saved.masterTempoB)
        deckA.applyTempo()
        deckB.applyTempo()
        val isolator = saved.isolator
        deckA.setIsolator(isolator)
        deckB.setIsolator(isolator)
        applyDeckEq(DeckId.A)
        applyDeckEq(DeckId.B)
        if (settings.snapshot().masterControlsSystemVolume) {
            applySystemVolume(mixer.master)
        }
        applyVolumes()
        publish()
        ContextCompat.registerReceiver(
            app,
            volumeReceiver,
            IntentFilter(VOLUME_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch {
            var previous = settings.snapshot().runInBackground
            settings.state.collect { next ->
                if (next.runInBackground == previous) return@collect
                previous = next.runInBackground
                serviceNeeded = false
                publish()
            }
        }
    }

    fun addListener(listener: (EngineUi) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (EngineUi) -> Unit) {
        listeners.remove(listener)
    }

    fun showBanner(text: String) {
        banner = text
        publish()
    }

    fun dismissBanner() {
        banner = null
        publish()
    }

    fun reloadSavedSettings() {
        val saved = settings.snapshot()
        mixer = saved.mixer
        playlistAutoMix = saved.playlistAutoMix
        queueAutoMix = saved.queueAutoMix
        playlistLoop = saved.playlistLoop
        playlistOverlap = saved.playlistOverlap
        queueOverlap = saved.queueOverlap
        autoSync = saved.autoSync
        autoGainDb = saved.autoGainDb
        val isolator = saved.isolator
        deckA.setIsolator(isolator)
        deckB.setIsolator(isolator)
        refreshAutoGain(DeckId.A, force = true)
        refreshAutoGain(DeckId.B, force = true)
        transition = null
        applyDeckEq(DeckId.A)
        applyDeckEq(DeckId.B)
        if (saved.masterControlsSystemVolume) {
            applySystemVolume(mixer.master)
        }
        applyVolumes()
        deckA.trackId?.let { reloadCues(it) }
        deckB.trackId?.let { reloadCues(it) }
        publish()
    }

    fun applyOutput(device: AudioDeviceInfo?) {
        runCatching { nativeHost.setOutputDevice(device) }
    }

    fun suspendOutput() {
        pauseAudible()
        nativeHost.stopStream()
    }

    fun resumeOutput() {
        nativeHost.startStream()
    }

    fun hasActivePlaylist(): Boolean = activePlaylistId != null

    fun setMode(next: PlayMode) {
        if (mode == next) return
        mode = next
        armed = null
        transition = null
        if (next == PlayMode.MANUAL) {
            // Queue and playlist park the crossfader on the program deck.
            // Manual starts from the middle so the deck that is played is heard.
            if (!anyPlaying()) {
                setCrossfader(0.5f, fromUser = false)
                persistMixer()
            } else {
                publish()
            }
            return
        }
        scope.launch {
            if (next == PlayMode.PLAYLIST) {
                val id = activePlaylistId
                if (id == null) {
                    sequence = emptyList()
                    sequenceKind = PlayMode.PLAYLIST
                    cursor = -1
                } else {
                    loadSequence(PlayMode.PLAYLIST, id)
                    if (anyPlaying()) cursor = -1
                }
            } else {
                loadSequence(PlayMode.QUEUE, null)
                if (anyPlaying()) cursor = -1
            }
            publish()
        }
    }

    fun setView(next: DeckView) {
        view = next
        publish()
    }

    fun setAutoSync(enabled: Boolean) {
        autoSync = enabled
        settings.setAutoSync(enabled)
        publish()
    }

    fun setPlaylistAutoMix(enabled: Boolean) {
        playlistAutoMix = enabled
        settings.setPlaylistAutoMix(enabled)
        publish()
    }

    fun setQueueAutoMix(enabled: Boolean) {
        queueAutoMix = enabled
        settings.setQueueAutoMix(enabled)
        publish()
    }

    fun setPlaylistLoop(enabled: Boolean) {
        playlistLoop = enabled
        settings.setPlaylistLoop(enabled)
        publish()
    }

    fun setPlaylistOverlap(seconds: Int) {
        playlistOverlap = MixMath.clampOverlap(seconds)
        settings.setPlaylistOverlap(playlistOverlap)
        publish()
    }

    fun setQueueOverlap(seconds: Int) {
        queueOverlap = MixMath.clampOverlap(seconds)
        settings.setQueueOverlap(queueOverlap)
        publish()
    }

    fun setAutoGainDb(db: Int) {
        autoGainDb = MixMath.clampAutoGainDb(db)
        settings.setAutoGainDb(autoGainDb)
        refreshAutoGain(DeckId.A, force = true)
        refreshAutoGain(DeckId.B, force = true)
        applyVolumes()
        publish()
    }

    fun setIsolator(enabled: Boolean) {
        settings.setIsolator(enabled)
        deckA.setIsolator(enabled)
        deckB.setIsolator(enabled)
        applyDeckEq(DeckId.A)
        applyDeckEq(DeckId.B)
    }

    fun setMasterControlsSystemVolume(enabled: Boolean) {
        if (settings.snapshot().masterControlsSystemVolume == enabled) return
        settings.setMasterControlsSystemVolume(enabled)
        if (enabled) {
            applySystemVolume(mixer.master)
        }
        applyVolumes()
        publish()
    }

    fun nudgeOverlap(delta: Int) {
        if (mode == PlayMode.QUEUE) {
            setQueueOverlap(queueOverlap + delta)
        } else {
            setPlaylistOverlap(playlistOverlap + delta)
        }
    }

    fun rememberLoad(place: LoadPlace) {
        loadPlaceFlow.value = place
    }

    fun loadTrack(deckId: DeckId, trackId: String) {
        if (settings.snapshot().ejectLock) {
            val target = deck(deckId)
            if (target.player.isPlaying || target.pendingStart) return
        }
        scope.launch {
            val track = library.track(trackId) ?: return@launch
            when (TrackLoadGate.decide(track)) {
                LoadGate.Damaged -> {
                    showBanner(app.getString(R.string.file_damaged))
                    return@launch
                }
                LoadGate.Pending -> {
                    library.requestAnalysis(trackId)
                    return@launch
                }
                LoadGate.Unreadable -> {
                    showBanner(app.getString(R.string.unreadable))
                    return@launch
                }
                LoadGate.Allow -> Unit
            }
            val uri = library.resolve(trackId, track.playUri)
            if (uri == null || !track.readable) {
                showBanner(app.getString(R.string.unreadable))
                return@launch
            }
            if (deckId != program) {
                armed = null
                transition = null
            }
            loadPrepared(
                deckId,
                Seq(track.id, track.id, track.title, track.artist, track.durationMs, uri, true),
                byUser = true,
                autoStart = false,
            )
        }
    }

    fun toggle(deckId: DeckId) {
        val deck = deck(deckId)
        if (deck.trackId == null) return
        if (deck.cuePreview) {
            deck.cuePreview = false
            if (mode != PlayMode.MANUAL && deck.userUnplayed && deckId != program) {
                program = deckId
                armed = null
                transition = null
            }
            deck.userUnplayed = false
            deck.acceptEnd = true
            publish()
            return
        }
        if (deck.player.isPlaying || deck.pendingStart) pause(deckId) else play(deckId, manual = true)
    }

    fun pauseAudible() {
        if (deckA.player.isPlaying || deckA.pendingStart) pause(DeckId.A)
        if (deckB.player.isPlaying || deckB.pendingStart) pause(DeckId.B)
    }

    fun pause(deckId: DeckId) {
        val deck = deck(deckId)
        deck.phaseToken += 1
        deck.applyTempo()
        deck.captureAnchor()
        cancelCueHold(deckId)
        deck.cuePreview = false
        deck.playWhenGainReady = false
        deck.cancelPending()
        deck.player.pause()
        publish()
    }

    fun seekFraction(deckId: DeckId, fraction: Float) {
        val duration = deck(deckId).duration()
        if (duration <= 0L) return
        seek(deckId, (duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    fun seek(deckId: DeckId, positionMs: Long) {
        val deck = deck(deckId)
        deck.phaseToken += 1
        if (deck.tempo.syncLocked) {
            deck.tempo = deck.tempo.copy(syncLocked = false)
            deck.syncLockHeld = false
        }
        deck.applyTempo()
        deck.player.seekTo(positionMs.coerceIn(0L, deck.duration()))
        deck.captureAnchor()
        publish()
    }

    fun jog(deckId: DeckId, steps: Int) {
        if (steps == 0) return
        val deck = deck(deckId)
        if (deck.tempo.syncLocked) {
            deck.phaseOffsetMs += steps * 2.0
        } else {
            deck.bendForJog(steps)
        }
        publish()
    }

    fun setTempoRate(deckId: DeckId, rate: Double) {
        val deck = deck(deckId)
        if (deck.tempo.syncLocked) {
            deck.tempo = deck.tempo.copy(syncLocked = false)
            deck.syncLockHeld = false
        }
        deck.faderWaiting = false
        deck.setRate(rate)
        val other = deck(deckId.other())
        if (other.tempo.syncLocked) matchFollower(other, deck, lock = true, autoLimit = autoSync)
        publish()
    }

    fun setMasterTempo(deckId: DeckId, enabled: Boolean) {
        val deck = deck(deckId)
        deck.tempo = deck.tempo.copy(masterTempo = enabled)
        deck.applyTempo()
        settings.setMasterTempo(deckId, enabled)
        publish()
    }

    fun cycleTempoRange(deckId: DeckId) {
        val deck = deck(deckId)
        val next = deck.tempo.range.next().let { if (deck.tempo.range == TempoRange.WIDE) TempoRange.R6 else it }
        deck.tempo = deck.tempo.copy(range = next, rate = TempoMath.clamp(deck.tempo.rate, next))
        settings.setTempoRange(deckId, next)
        deck.applyTempo()
        publish()
    }

    fun resetTempo(deckId: DeckId) {
        val deck = deck(deckId)
        deck.tempo = deck.tempo.copy(rate = 1.0, syncLocked = false)
        deck.syncLockHeld = false
        deck.faderWaiting = true
        deck.applyTempo()
        publish()
    }

    fun nudgeTempo(deckId: DeckId, steps: Int) {
        val deck = deck(deckId)
        if (deck.tempo.syncLocked) {
            deck.tempo = deck.tempo.copy(syncLocked = false)
            deck.syncLockHeld = false
        }
        val step = deck.tempo.range.fineStep / 100.0
        deck.setRate(deck.tempo.rate + steps * step)
        publish()
    }

    fun offerFader(deckId: DeckId, normalized: Double) {
        val deck = deck(deckId)
        val saved = settings.snapshot()
        val signed = if (saved.invertTempoFader) -normalized else normalized
        val current = TempoMath.faderFromRate(deck.tempo.rate, deck.tempo.range)
        if (!TempoMath.faderCaughtUp(signed, current, deck.tempo.range, deck.faderWaiting)) return
        deck.faderWaiting = false
        if (deck.tempo.syncLocked) {
            deck.tempo = deck.tempo.copy(syncLocked = false)
            deck.syncLockHeld = false
        }
        deck.setRate(TempoMath.rateFromFader(signed, deck.tempo.range))
        publish()
    }

    fun editGrid(deckId: DeckId, edit: (EditableGrid) -> EditableGrid) {
        val deck = deck(deckId)
        val trackId = deck.trackId ?: return
        val bpm = deck.bpm ?: return
        val first = deck.firstBeatMs ?: return
        val next = edit(EditableGrid(bpm.toDouble(), first, deck.downbeatBeatIndex))
        deck.bpm = next.bpm.toFloat()
        deck.firstBeatMs = next.firstBeatMs
        deck.downbeatBeatIndex = next.downbeatBeatIndex
        deck.downbeatConfident = true
        deck.gridLocked = true
        deck.syncLockHeld = deck.syncLockHeld && SyncPolicy.holdLock(deck.tempoStable)
        publish()
        scope.launch {
            db.tracks().updateGrid(
                trackId,
                next.bpm.toFloat(),
                next.firstBeatMs,
                next.downbeatBeatIndex,
                true,
                deck.tempoStable,
            )
        }
    }

    /** Drop the lock and measure the file again. */
    fun resetGrid(deckId: DeckId) {
        val deck = deck(deckId)
        val trackId = deck.trackId ?: return
        deck.gridLocked = false
        publish()
        scope.launch {
            db.tracks().unlockGrid(trackId)
            library.requestAnalysis(trackId)
        }
    }

    fun sync(deckId: DeckId) {
        val deck = deck(deckId)
        val other = deck(deckId.other())
        if (deck.tempo.syncLocked) {
            deck.tempo = deck.tempo.copy(syncLocked = false)
            deck.syncLockHeld = false
            publish()
            return
        }
        if (!canSync(deck, other)) return
        deck.userUnplayed = false
        deck.acceptEnd = true
        requestFocus()
        if (!deck.player.isPlaying) deck.pendingStart = true
        val lock = SyncPolicy.holdLock(deck.tempoStable) && SyncPolicy.holdLock(other.tempoStable)
        matchFollower(deck, other, lock, autoLimit = false)
        seekInPhase(deck, other)
        ensureTick()
        publish()
    }

    private fun matchFollower(deck: DeckPlayer, leader: DeckPlayer, lock: Boolean, autoLimit: Boolean): Boolean {
        val leaderBpm = leader.bpm?.toDouble() ?: return false
        val followerBpm = deck.bpm?.toDouble() ?: return false
        val matched = TempoMath.matchRate(leaderBpm, leader.tempo.rate, followerBpm)
        val rate = TempoMath.syncRate(matched, deck.tempo.range, autoLimit)
        if (rate == null) {
            deck.tempo = deck.tempo.copy(syncLocked = false)
            deck.syncLockHeld = false
            deck.applyTempo()
            return false
        }
        deck.tempo = deck.tempo.copy(
            rate = rate,
            syncLocked = lock,
        )
        deck.baseRate = deck.tempo.rate
        deck.phaseOffsetMs = 0.0
        deck.faderWaiting = true
        deck.syncLockHeld = lock
        deck.applyTempo()
        return true
    }

    /**
     * T-TEMPO-5 plays through these decks and [sync], so the measurement runs the real lock.
     * A copied lock on two extra players never reaches [runSyncLock].
     */
    internal fun armSyncProbe(file: File, leaderBpm: Float, followerBpm: Float) {
        program = DeckId.A
        prepareProbeDeck(deckA, file, leaderBpm)
        prepareProbeDeck(deckB, file, followerBpm)
    }

    internal fun syncProbeSample(): SyncProbeSample {
        val follower = deckB
        val leader = deckA
        val media = phaseSlip(follower, leader)
        return SyncProbeSample(
            leaderPos = leader.position(),
            followerPos = follower.position(),
            leaderSpeed = leader.player.playbackParameters.speed,
            followerSpeed = follower.player.playbackParameters.speed,
            leaderRate = leader.tempo.rate,
            followerRate = follower.tempo.rate,
            syncLocked = follower.tempo.syncLocked,
            nudging = follower.nudging(),
            heardSlip = TempoMath.heardSlipMs(media, follower.tempo.rate) - follower.phaseOffsetMs,
        )
    }

    internal fun stopSyncProbe() {
        pause(DeckId.A)
        pause(DeckId.B)
        deckA.tempo = deckA.tempo.copy(syncLocked = false)
        deckB.tempo = deckB.tempo.copy(syncLocked = false)
        deckA.syncLockHeld = false
        deckB.syncLockHeld = false
        deckA.player.clearMediaItems()
        deckB.player.clearMediaItems()
        publish()
    }

    private fun prepareProbeDeck(deck: DeckPlayer, file: File, bpm: Float) {
        deck.phaseToken += 1
        deck.trackId = "tempo5"
        deck.bpm = bpm
        deck.firstBeatMs = 0L
        deck.tempoStable = true
        deck.syncLockHeld = false
        deck.storedDuration = 3_600_000L
        deck.baseRate = 1.0
        deck.endNudge()
        deck.tempo = DeckTempo(rate = 1.0, range = TempoRange.R16, masterTempo = false)
        deck.prepare(Uri.fromFile(file))
        deck.player.playWhenReady = true
        deck.player.play()
        deck.applyTempo()
    }

    fun onCue(deckId: DeckId, slot: Int, delete: Boolean) {
        val deck = deck(deckId)
        val trackId = deck.trackId ?: return
        if (slot !in 0 until MixMath.MAX_CUES) return
        val known = deck.cues.getOrNull(slot)
        if (!delete && known != null) {
            recallHotCue(deckId, trackId, known)
            return
        }
        scope.launch {
            if (delete) {
                library.clearCue(trackId, slot)
            } else {
                val stored = library.cues(trackId)
                val existing = stored.firstOrNull { it.slot == slot }
                if (existing == null) {
                    val hotCount = stored.count { it.slot in 0 until MixMath.MAX_CUES }
                    if (!MixMath.canAddCue(hotCount)) return@launch
                    library.putCue(trackId, slot, snapPosition(deck, deck.position()))
                } else {
                    recallHotCue(deckId, trackId, existing.positionMs)
                }
            }
            reloadCues(trackId)
            publish()
        }
    }

    private fun recallHotCue(deckId: DeckId, trackId: String, positionMs: Long) {
        val deck = deck(deckId)
        val other = deck(deckId.other())
        val position = snapPosition(deck, positionMs.coerceIn(0L, deck.duration()))
        val thisPlaying = deck.player.isPlaying
        val otherPlaying = other.player.isPlaying
        if (!settings.snapshot().gateCue && otherPlaying && canSync(deck, other)) {
            val future = other.position() + (seekLatencyMs * other.tempo.rate).toLong()
            val target = SyncMath.alignedPositionMs(
                position,
                deck.firstBeatMs ?: 0L,
                deck.bpm ?: 1f,
                future,
                other.firstBeatMs ?: 0L,
                other.bpm ?: 1f,
                deck.duration(),
            )
            deck.applyTempo()
            deck.seekTo(target) { publish() }
            if (!thisPlaying) {
                deck.player.playWhenReady = true
                deck.player.play()
            }
            return
        }
        if (!settings.snapshot().gateCue && thisPlaying && deck.bpm != null && deck.firstBeatMs != null) {
            val target = TempoMath.phaseHoldTarget(
                position,
                deck.position(),
                seekLatencyMs,
                deck.firstBeatMs ?: 0L,
                deck.bpm ?: 1f,
            )
            deck.applyTempo()
            deck.player.seekTo(target.coerceIn(0L, deck.duration()))
            publish()
            return
        }
        if (settings.snapshot().gateCue) {
            val delay = quantizeDelay(quantizeClock(deck))
            runOnGrid(deck, delay) {
                pause(deckId)
                deck.player.seekTo(position)
                publish()
            }
        } else {
            playFrom(deckId, position)
        }
        if (settings.snapshot().smartCue) storeMainCue(trackId, position)
    }

    fun playHeldCue(deckId: DeckId, positionMs: Long) {
        val deck = deck(deckId)
        if (deck.trackId == null || !settings.snapshot().gateCue) return
        if (deck.player.isPlaying || deck.pendingStart) return
        playFrom(deckId, positionMs)
    }

    fun cueDown(deckId: DeckId) {
        val deck = deck(deckId)
        if (deck.trackId == null) return
        val playing = deck.player.isPlaying || deck.pendingStart
        if (CuePoints.onPress(playing) == CuePoints.Press.ReturnAndPause) {
            val cue = deck.cueMs.coerceIn(0L, deck.duration())
            val delay = quantizeDelay(quantizeClock(deck))
            runOnGrid(deck, delay) {
                deck.cuePreview = false
                pause(deckId)
                deck.player.seekTo(cue)
                publish()
            }
            return
        }
        armCueHold(deckId)
    }

    fun cueUp(deckId: DeckId) {
        val deck = deck(deckId)
        val waiting = deck.cueHoldArmed
        cancelCueHold(deckId)
        if (!waiting) return
        val trackId = deck.trackId ?: return
        if (deck.player.isPlaying || deck.pendingStart) return
        val position = snapPosition(deck, deck.position().coerceIn(0L, deck.duration()))
        if (!CuePoints.storesOnShortRelease(position, deck.cueMs)) return
        storeMainCue(trackId, position)
    }

    private fun storeMainCue(trackId: String, position: Long) {
        if (deckA.trackId == trackId) deckA.cueMs = position
        if (deckB.trackId == trackId) deckB.cueMs = position
        scope.launch {
            library.putCue(trackId, CuePoints.MAIN_SLOT, position)
            if (deckA.trackId == trackId) deckA.cueMs = position
            if (deckB.trackId == trackId) deckB.cueMs = position
            publish()
        }
        publish()
    }

    private fun armCueHold(deckId: DeckId) {
        cancelCueHold(deckId)
        val deck = deck(deckId)
        deck.cueHoldArmed = true
        val job = scope.launch {
            delay(CuePoints.HOLD_MS)
            if (deck.cueHoldArmed) startCueHold(deckId)
        }
        if (deckId == DeckId.A) cueHoldA = job else cueHoldB = job
    }

    private fun startCueHold(deckId: DeckId) {
        val deck = deck(deckId)
        if (deck.trackId == null || !deck.cueHoldArmed) return
        if (deck.player.isPlaying || deck.pendingStart) return
        deck.cueHoldArmed = false
        playFrom(deckId, deck.cueMs.coerceIn(0L, deck.duration()))
    }

    private fun playFrom(deckId: DeckId, positionMs: Long) {
        val deck = deck(deckId)
        if (deck.trackId == null) return
        deck.phaseToken += 1
        deck.applyTempo()
        cancelCueHold(deckId)
        deck.cuePreview = false
        deck.cancelPending()
        val position = positionMs.coerceIn(0L, deck.duration())
        val delay = quantizeDelay(quantizeClock(deck))
        if (delay > 0L && !deck.player.isPlaying) {
            deck.pendingStart = true
            publish()
        }
        runOnGrid(deck, delay) {
            deck.player.seekTo(position)
            deck.acceptEnd = true
            deck.userUnplayed = false
            if (!deck.player.isPlaying) {
                requestFocus()
                deck.pendingStart = true
                deck.player.playWhenReady = true
                deck.player.play()
                ensureTick()
            }
            publish()
        }
    }

    private fun cancelCueHold(deckId: DeckId) {
        val job = if (deckId == DeckId.A) cueHoldA else cueHoldB
        job?.cancel()
        if (deckId == DeckId.A) cueHoldA = null else cueHoldB = null
        deck(deckId).cueHoldArmed = false
    }

    fun setGainAuto(deckId: DeckId, auto: Boolean) {
        mixer = if (deckId == DeckId.A) {
            if (auto) mixer.copy(gainAutoA = true) else mixer.copy(gainAutoA = false, gainKnobA = displayedGain(DeckId.A))
        } else {
            if (auto) mixer.copy(gainAutoB = true) else mixer.copy(gainAutoB = false, gainKnobB = displayedGain(DeckId.B))
        }
        persistMixer()
        if (auto) refreshAutoGain(deckId, force = true)
        applyVolumes()
        publish()
    }

    fun setGainKnob(deckId: DeckId, knob: Float) {
        val value = knob.coerceIn(0f, 1f)
        mixer = if (deckId == DeckId.A) {
            mixer.copy(gainAutoA = false, gainKnobA = value)
        } else {
            mixer.copy(gainAutoB = false, gainKnobB = value)
        }
        persistMixer()
        applyVolumes()
        publish()
    }

    fun setEq(deckId: DeckId, band: EqBand, value: Float) {
        val v = value.coerceIn(-1f, 1f)
        mixer = when (deckId) {
            DeckId.A -> when (band) {
                EqBand.HI -> mixer.copy(eqHiA = v)
                EqBand.MID -> mixer.copy(eqMidA = v)
                EqBand.LOW -> mixer.copy(eqLowA = v)
            }
            DeckId.B -> when (band) {
                EqBand.HI -> mixer.copy(eqHiB = v)
                EqBand.MID -> mixer.copy(eqMidB = v)
                EqBand.LOW -> mixer.copy(eqLowB = v)
            }
        }
        applyDeckEq(deckId)
        persistMixer()
        publish()
    }

    fun flat(deckId: DeckId) {
        mixer = if (deckId == DeckId.A) {
            mixer.copy(eqHiA = 0f, eqMidA = 0f, eqLowA = 0f)
        } else {
            mixer.copy(eqHiB = 0f, eqMidB = 0f, eqLowB = 0f)
        }
        applyDeckEq(deckId)
        persistMixer()
        publish()
    }

    fun setChannel(deckId: DeckId, value: Float, fromUser: Boolean) {
        if (fromUser) handoff()
        val v = value.coerceIn(0f, 1f)
        mixer = if (deckId == DeckId.A) mixer.copy(channelA = v) else mixer.copy(channelB = v)
        if (fromUser) persistMixer()
        applyVolumes()
        publish()
    }

    fun setCrossfader(value: Float, fromUser: Boolean) {
        if (fromUser) handoff()
        mixer = mixer.copy(crossfader = value.coerceIn(0f, 1f))
        if (fromUser) persistMixer()
        applyVolumes()
        publish()
    }

    private fun openCrossfaderIfSilent(deckId: DeckId) {
        val other = deck(deckId.other())
        val otherPlaying = other.player.isPlaying || other.pendingStart
        if (!MixMath.manualPlayNeedsOpenCrossfader(
                deckId == DeckId.A,
                mixer.crossfader,
                settings.snapshot().crossfaderCurve,
                other.trackId != null,
                otherPlaying,
            )
        ) {
            return
        }
        setCrossfader(0.5f, fromUser = false)
        persistMixer()
    }

    fun setCrossfaderCurve(curve: CrossfaderCurve) {
        settings.setCrossfaderCurve(curve)
        applyVolumes()
        publish()
    }

    fun setMaster(value: Float) {
        mixer = mixer.copy(master = value.coerceIn(0f, 1f))
        persistMixer()
        if (settings.snapshot().masterControlsSystemVolume) {
            applySystemVolume(mixer.master)
        }
        applyVolumes()
        publish()
    }

    fun startPlaylist(id: String) {
        scope.launch {
            val name = lists.playlistName(id) ?: return@launch
            val entries = lists.resolvedPlaylist(id)
            if (entries.isEmpty()) {
                showBanner(app.getString(R.string.empty_playlist))
                return@launch
            }
            if (entries.none { it.available }) {
                showBanner(app.getString(R.string.no_playable))
                return@launch
            }
            val same = mode == PlayMode.PLAYLIST && activePlaylistId == id && anyPlaying()
            activePlaylistId = id
            activePlaylistName = name
            mode = PlayMode.PLAYLIST
            sequenceKind = PlayMode.PLAYLIST
            sequence = entries.map { it.toSeq() }
            armed = null
            transition = null
            if (!anyPlaying()) {
                cursor = -1
                startFirst()
            } else if (!same) {
                cursor = -1
            }
            publish()
        }
    }

    fun startQueue() {
        scope.launch {
            val entries = lists.resolvedQueue()
            if (entries.isEmpty()) {
                showBanner(app.getString(R.string.empty_queue))
                return@launch
            }
            if (entries.none { it.available }) {
                showBanner(app.getString(R.string.no_playable))
                return@launch
            }
            val same = mode == PlayMode.QUEUE && anyPlaying()
            mode = PlayMode.QUEUE
            sequenceKind = PlayMode.QUEUE
            sequence = entries.map { it.toSeq() }
            armed = null
            transition = null
            if (!anyPlaying()) {
                cursor = -1
                startFirst()
            } else if (!same) {
                cursor = -1
            }
            publish()
        }
    }

    fun onTrackAnalyzed(trackId: String, previousFirstBeatMs: Long?) {
        scope.launch {
            val track = library.track(trackId) ?: return@launch
            val beat = track.firstBeatMs
            if (beat != null) ensureBeatCue(trackId, beat, previousFirstBeatMs)
            for (deck in listOf(deckA, deckB)) {
                if (deck.trackId != trackId) continue
                deck.bpm = track.bpm
                deck.firstBeatMs = track.firstBeatMs
                deck.downbeatBeatIndex = track.downbeatBeatIndex
                deck.downbeatConfident = track.downbeatConfident
                deck.tempoStable = track.tempoStable
                deck.gridLocked = track.gridLocked
                deck.syncLockHeld = deck.syncLockHeld && SyncPolicy.holdLock(track.tempoStable)
                if (!gainHeld(deck) && (!deck.autoGainSettled || deck.rms <= 0.0001f)) {
                    deck.rms = track.rms ?: 0f
                    if (deck.mediaReady) applyNativePeak(deck)
                    applyPeakAwareGain(deck)
                    if (deck.mediaReady && deck.libraryGainReady) deck.autoGainSettled = true
                    applyVolumes()
                }
                deck.waveform = loadWaveform(trackId)
                if (track.durationMs > 0) deck.storedDuration = track.durationMs
            }
            if (beat != null) reloadCues(trackId)
            publish()
        }
    }

    fun onLibraryChanged() {
        if (mode == PlayMode.MANUAL) return
        scope.launch {
            refreshSequence()
            publish()
        }
    }

    /** Reload playlist/queue autoplay after tracks were added, removed, or reordered. */
    fun onListsChanged() {
        onLibraryChanged()
    }

    private fun startFirst() {
        val index = AutoplayPlanner.firstPlayable(sequence.map { it.available }) ?: return
        program = DeckId.A
        cursor = index
        deckA.userUnplayed = false
        deckB.userUnplayed = false
        armed = null
        transition = null
        // Crossfade needs auto mix. Autoplay with an overlap time turns it on.
        if (currentOverlap() > 0) {
            when (sequenceKind) {
                PlayMode.PLAYLIST -> if (!playlistAutoMix) setPlaylistAutoMix(true)
                PlayMode.QUEUE -> if (!queueAutoMix) setQueueAutoMix(true)
                PlayMode.MANUAL -> Unit
            }
        }
        setChannel(DeckId.A, 1f, fromUser = false)
        setCrossfader(0f, fromUser = false)
        persistMixer()
        loadPrepared(DeckId.A, sequence[index], byUser = false, autoStart = true)
    }

    private suspend fun loadSequence(kind: PlayMode, playlistId: String?) {
        val entries = if (kind == PlayMode.PLAYLIST && playlistId != null) {
            activePlaylistName = lists.playlistName(playlistId)
            lists.resolvedPlaylist(playlistId)
        } else {
            lists.resolvedQueue()
        }
        sequenceKind = kind
        sequence = entries.map { it.toSeq() }
    }

    private suspend fun refreshSequence() {
        when (mode) {
            PlayMode.PLAYLIST -> {
                val id = activePlaylistId ?: return
                val currentId = sequence.getOrNull(cursor)?.entryId
                val armedId = armed?.let { sequence.getOrNull(it)?.entryId }
                val mix = transition
                val mixId = mix?.let { sequence.getOrNull(it.index)?.entryId }
                loadSequence(PlayMode.PLAYLIST, id)
                cursor = remapCursor(currentId)
                armed = indexOfEntry(armedId)
                if (mix != null) {
                    val remapped = indexOfEntry(mixId)
                    transition = if (remapped != null) mix.copy(index = remapped) else null
                }
            }
            PlayMode.QUEUE -> {
                val currentId = sequence.getOrNull(cursor)?.entryId
                val armedId = armed?.let { sequence.getOrNull(it)?.entryId }
                val mix = transition
                val mixId = mix?.let { sequence.getOrNull(it.index)?.entryId }
                loadSequence(PlayMode.QUEUE, null)
                cursor = remapCursor(currentId)
                armed = indexOfEntry(armedId)
                if (mix != null) {
                    val remapped = indexOfEntry(mixId)
                    transition = if (remapped != null) mix.copy(index = remapped) else null
                }
            }
            PlayMode.MANUAL -> Unit
        }
        syncPreloadedDeck()
    }

    /** Keep the idle opposite deck on the track the refreshed list will play next. */
    private fun syncPreloadedDeck() {
        if (mode == PlayMode.MANUAL || transition != null) return
        val otherId = program.other()
        val other = deck(otherId)
        if (other.userUnplayed || other.player.isPlaying || other.pendingStart) return
        val next = nextInSequence()
        if (next == null) {
            armed = null
            if (other.trackId != null) unloadDeck(otherId)
            return
        }
        val item = sequence[next]
        if (other.trackId == item.trackId) {
            armed = next
            return
        }
        if (other.trackId != null || armed != null) {
            armed = next
            loadPrepared(otherId, item, byUser = false, autoStart = false)
        }
    }

    private fun unloadDeck(deckId: DeckId) {
        val deck = deck(deckId)
        cancelCueHold(deckId)
        deck.resetMedia()
        deck.trackId = null
        deck.title = ""
        deck.artist = ""
        deck.storedDuration = 0L
        deck.bpm = null
        deck.firstBeatMs = null
        deck.waveform = null
        deck.cues = List(MixMath.MAX_CUES) { null }
        deck.cueMs = 0L
        deck.userUnplayed = false
    }

    private fun indexOfEntry(entryId: String?): Int? =
        entryId?.let { id -> sequence.indexOfFirst { it.entryId == id }.takeIf { it >= 0 } }

    private fun remapCursor(currentEntryId: String?): Int {
        indexOfEntry(currentEntryId)?.let { return it }
        val playingId = deck(program).trackId
        if (playingId != null) {
            val byTrack = sequence.indexOfFirst { it.trackId == playingId }
            if (byTrack >= 0) return byTrack
        }
        return cursor.coerceIn(-1, sequence.lastIndex.coerceAtLeast(-1))
    }

    private fun loadPrepared(deckId: DeckId, item: Seq, byUser: Boolean, autoStart: Boolean) {
        val uri = item.playUri ?: return
        scope.launch {
            val track = library.track(item.trackId)
            when (TrackLoadGate.decide(track)) {
                LoadGate.Damaged -> {
                    showBanner(app.getString(R.string.file_damaged))
                    return@launch
                }
                LoadGate.Pending -> {
                    library.requestAnalysis(item.trackId)
                    return@launch
                }
                LoadGate.Unreadable -> {
                    if (byUser) showBanner(app.getString(R.string.unreadable))
                    return@launch
                }
                LoadGate.Allow -> Unit
            }
            if (!byUser) noteAutomaticLoad(item)
            val deck = deck(deckId)
            cancelCueHold(deckId)
            deck.pendingLoad = DeckPlayer.PendingLoad(
                trackId = item.trackId,
                title = item.title,
                artist = item.artist,
                durationMs = item.durationMs,
                byUser = byUser,
                autoStart = autoStart,
            )
            deck.prepare(Uri.parse(uri))
        }
    }

    private fun applySuccessfulLoad(deckId: DeckId) {
        val deck = deck(deckId)
        val pending = deck.pendingLoad ?: return
        deck.pendingLoad = null
        deck.trackId = pending.trackId
        deck.title = pending.title
        deck.artist = pending.artist
        deck.storedDuration = pending.durationMs
        deck.userUnplayed = pending.byUser && !pending.autoStart
        deck.bpm = null
        deck.firstBeatMs = null
        val savedTempo = settings.snapshot()
        val keptRate = if (savedTempo.resetTempoOnLoad) 1.0 else deck.tempo.rate
        deck.tempo = DeckTempo(
            rate = keptRate,
            range = if (deckId == DeckId.A) savedTempo.tempoRangeA else savedTempo.tempoRangeB,
            masterTempo = if (deckId == DeckId.A) savedTempo.masterTempoA else savedTempo.masterTempoB,
            syncLocked = false,
        )
        deck.faderWaiting = true
        deck.applyTempo()
        deck.downbeatBeatIndex = 0
        deck.downbeatConfident = true
        deck.tempoStable = true
        deck.gridLocked = false
        deck.syncLockHeld = false
        deck.rms = 0f
        deck.peak = null
        deck.autoGainLinear = 1f
        deck.peakCapped = false
        deck.autoGainSettled = false
        deck.libraryGainReady = false
        deck.playWhenGainReady = pending.autoStart
        deck.playWhenGainReadyManual = false
        applyDeckVolume(deckId)
        deck.waveform = loadWaveform(pending.trackId)
        deck.cues = List(MixMath.MAX_CUES) { null }
        deck.cueMs = 0L
        deck.player.seekTo(0)
        deck.player.playWhenReady = false
        scope.launch {
            val track = library.track(pending.trackId)
            if (deck.trackId != pending.trackId) return@launch
            deck.bpm = track?.bpm
            deck.firstBeatMs = track?.firstBeatMs
            deck.downbeatBeatIndex = track?.downbeatBeatIndex ?: 0
            deck.downbeatConfident = track?.downbeatConfident ?: true
            deck.tempoStable = track?.tempoStable ?: true
            deck.gridLocked = track?.gridLocked ?: false
            deck.syncLockHeld = false
            assignAutoGain(deck, track?.rms ?: 0f, null)
            deck.libraryGainReady = true
            if ((track?.durationMs ?: 0L) > 0) deck.storedDuration = track?.durationMs ?: deck.storedDuration
            deck.waveform = loadWaveform(pending.trackId)
            val beat = track?.firstBeatMs
            if (beat != null) ensureBeatCue(pending.trackId, beat)
            reloadCues(pending.trackId)
            maybeFinishAutoGain(deckId)
            publish()
        }
        publish()
    }

    private fun play(deckId: DeckId, manual: Boolean) {
        val deck = deck(deckId)
        if (deck.trackId == null) return
        if (gainAuto(deckId) && !deck.autoGainSettled) {
            deck.playWhenGainReady = true
            deck.playWhenGainReadyManual = manual
            deck.pendingStart = true
            publish()
            return
        }
        deck.cuePreview = false
        cancelCueHold(deckId)
        if (manual && deck.ended) {
            deck.player.seekTo(0)
        }
        if (manual && mode != PlayMode.MANUAL && deck.userUnplayed && deckId != program) {
            program = deckId
            armed = null
            transition = null
        } else if (manual && armed != null && deckId == program.other() && !deck.userUnplayed) {
            cursor = armed ?: cursor
            armed = null
            transition = null
            program = deckId
        }
        deck.userUnplayed = false
        deck.acceptEnd = true
        requestFocus()
        if (manual && mode == PlayMode.MANUAL) {
            openCrossfaderIfSilent(deckId)
        }
        val other = deck(deckId.other())
        val tempoMatched = autoSync && canSync(deck, other) && matchFollower(
            deck,
            other,
            lock = SyncPolicy.holdLock(deck.tempoStable) && SyncPolicy.holdLock(other.tempoStable),
            autoLimit = true,
        )
        // Quantize locks a manual start to the other deck's beat, so two copies cannot gallop.
        val phaseLock = manual && canSync(deck, other) && (autoSync || settings.snapshot().quantize)
        val delayedStart = !manual && canSync(deck, other) && autoSync
        // One alignment is allowed on a drifting grid. A held lock is not.
        deck.syncLockHeld = tempoMatched && (phaseLock || delayedStart) && SyncPolicy.holdLock(deck.tempoStable) && autoSync
        if (phaseLock) {
            deck.acceptEnd = true
            deck.pendingStart = true
            seekInPhase(deck, other)
            ensureTick()
        } else if (delayedStart) {
            armStart(deck, quantizeDelay(other))
        } else {
            deck.pendingStart = !deck.player.isPlaying
            deck.player.playWhenReady = true
            deck.player.play()
        }
        applyVolumes()
        ensureTick()
        publish()
    }

    private fun armStart(deck: DeckPlayer, delayMs: Long) {
        deck.acceptEnd = true
        deck.schedule(delayMs) {
            deck.pendingStart = !deck.player.isPlaying
            deck.player.playWhenReady = true
            deck.player.play()
            applyVolumes()
            ensureTick()
            publish()
        }
        ensureTick()
    }

    private fun onDeckEnded(deckId: DeckId) {
        if (handlingEnd) return
        handlingEnd = true
        scope.launch {
            try {
                refreshSequence()
                finishEnded(deckId)
            } finally {
                handlingEnd = false
            }
        }
    }

    private fun finishEnded(deckId: DeckId) {
        if (mode == PlayMode.MANUAL || deckId != program) {
            publish()
            return
        }
        val finishedEntryId = if (sequenceKind == PlayMode.QUEUE) {
            sequence.getOrNull(cursor)?.entryId
        } else {
            null
        }
        val mix = transition
        if (mix != null && mix.from == deckId) {
            val incoming = deck(mix.to)
            if (!incoming.player.isPlaying && !incoming.pendingStart) {
                incoming.acceptEnd = true
                incoming.pendingStart = true
                incoming.player.playWhenReady = true
                incoming.player.play()
            }
            program = mix.to
            incoming.tempo = incoming.tempo.copy(syncLocked = false)
            incoming.syncLockHeld = false
            if (settings.snapshot().glideTempoAfterMix) glideToUnity(incoming)
            cursor = mix.index
            transition = null
            armed = null
            setCrossfader(if (program == DeckId.B) 1f else 0f, fromUser = false)
            persistMixer()
            consumePlayedQueueEntry(finishedEntryId)
            publish()
            return
        }
        val reserved = deck(program.other()).userUnplayed
        if (currentAutomix() && reserved) {
            consumePlayedQueueEntry(finishedEntryId)
            publish()
            return
        }
        val next = nextInSequence()
        if (next == null) {
            consumePlayedQueueEntry(finishedEntryId)
            publish()
            return
        }
        if (currentAutomix()) {
            val target = program.other()
            cursor = next
            program = target
            loadPrepared(target, sequence[next], byUser = false, autoStart = true)
            setChannel(target, 1f, fromUser = false)
            setCrossfader(if (target == DeckId.B) 1f else 0f, fromUser = false)
            persistMixer()
        } else {
            cursor = next
            setCrossfader(if (program == DeckId.B) 1f else 0f, fromUser = false)
            persistMixer()
            loadPrepared(program, sequence[next], byUser = false, autoStart = true)
        }
        consumePlayedQueueEntry(finishedEntryId)
    }

    /** A queue song leaves the list once it has played through. Playlists stay intact. */
    private fun consumePlayedQueueEntry(entryId: String?) {
        if (entryId == null || mode != PlayMode.QUEUE) return
        scope.launch {
            lists.removeQueue(entryId)
            refreshSequence()
            publish()
        }
    }

    private fun onDeckError(deckId: DeckId) {
        val deck = deck(deckId)
        deck.pendingLoad = null
        showBanner(app.getString(R.string.load_failed))
        if (!deck.mediaReady && mode != PlayMode.MANUAL && deckId == program) onDeckEnded(deckId)
    }

    private fun onTick() {
        animateTransition()
        runAutoplay()
        runSyncLock()
        val nowNanos = System.nanoTime()
        if (nowNanos - deckA.anchor.atNanos > 1_000_000_000L) deckA.captureAnchor()
        if (nowNanos - deckB.anchor.atNanos > 1_000_000_000L) deckB.captureAnchor()
        logStreamIfDue()
        publish()
    }

    private fun noteEmergencyLoops() {
        noteEmergency(deckA)
        noteEmergency(deckB)
    }

    private fun noteEmergency(deck: DeckPlayer) {
        if (!deck.sourceLost()) {
            if (deck.id == DeckId.A) emergencyToldA = false else emergencyToldB = false
            return
        }
        val told = if (deck.id == DeckId.A) emergencyToldA else emergencyToldB
        if (told) return
        if (deck.id == DeckId.A) emergencyToldA = true else emergencyToldB = true
        showBanner(app.getString(R.string.emergency_loop))
    }

    private fun logStreamIfDue() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastStreamLogMs < 5_000L) return
        lastStreamLogMs = now
        val info = nativeHost.engine.streamInfo()
        Log.i(
            "WeddingCueEngine",
            "sr=${info.sampleRate} burst=${info.framesPerBurst} perf=${info.performanceLabel()} " +
                "share=${info.sharingLabel()} mmap=${info.mmap} xruns=${info.xrunCount} " +
                "a=${deckA.player.isPlaying} b=${deckB.player.isPlaying}",
        )
    }

    private fun runSyncLock() {
        val now = android.os.SystemClock.elapsedRealtime()
        for (deck in listOf(deckA, deckB)) {
            if (!deck.tempo.syncLocked || deck.nudging()) {
                deck.slipCollect = 0
                continue
            }
            val leader = deck(deck.id.other())
            if (!leader.player.isPlaying) {
                deck.tempo = deck.tempo.copy(syncLocked = false)
                deck.syncLockHeld = false
                continue
            }
            val leaderBpm = leader.bpm?.toDouble()
            val followerBpm = deck.bpm?.toDouble()
            if (leaderBpm != null && followerBpm != null) {
                val matched = TempoMath.matchRate(leaderBpm, leader.tempo.rate, followerBpm)
                val allowed = TempoMath.syncRate(matched, deck.tempo.range, autoSync)
                if (allowed != null && kotlin.math.abs(allowed - deck.baseRate) >= 0.0001) {
                    deck.baseRate = allowed
                    deck.setRate(allowed)
                }
            }
            if (deck.slipCollect == 0 && now - deck.lastSlipAt < 500L) continue
            if (deck.slipCollect == 0) deck.lastSlipAt = now
            val slip = TempoMath.heardSlipMs(phaseSlip(deck, leader), deck.tempo.rate) - deck.phaseOffsetMs
            deck.slipSample[deck.slipCollect] = slip
            deck.slipCollect += 1
            if (deck.slipCollect < 3) continue
            deck.slipCollect = 0
            val stable = TempoMath.median3(deck.slipSample[0], deck.slipSample[1], deck.slipSample[2])
            when (val move = TempoMath.lockMove(stable, deck.tempo.masterTempo)) {
                LockMove.Hold -> Unit
                LockMove.Seek -> seekInPhase(deck, leader)
                is LockMove.Nudge -> deck.nudge(move.factor)
            }
        }
    }

    private fun glideToUnity(deck: DeckPlayer) {
        val start = deck.tempo.rate
        if (kotlin.math.abs(start - 1.0) < 0.0001) return
        val period = 60_000.0 / ((deck.bpm ?: 120f) * start.coerceAtLeast(0.5))
        val stepMs = period.toLong().coerceIn(80L, 2_000L)
        var beat = 0
        fun step() {
            beat++
            val rate = start + (1.0 - start) * beat / 16.0
            deck.tempo = deck.tempo.copy(rate = rate, syncLocked = false)
            deck.applyTempo()
            if (beat < 16) handler.postDelayed({ step() }, stepMs)
        }
        handler.postDelayed({ step() }, stepMs)
    }

    private fun runAutoplay() {
        if (mode == PlayMode.MANUAL || transition != null) return
        val playing = deck(program)
        if (!playing.player.isPlaying && !playing.pendingStart) return
        if (!playing.mediaReady) return
        if (!currentAutomix()) return
        val overlap = currentOverlap()
        if (overlap <= 0) return
        if (deck(program.other()).userUnplayed) return
        val remaining = playing.remaining()
        if (remaining == Long.MAX_VALUE) return
        if (armed == null && AutoplayPlanner.shouldPreload(remaining, overlap)) {
            val next = nextInSequence()
            if (next != null) {
                armed = next
                loadPrepared(program.other(), sequence[next], byUser = false, autoStart = false)
            }
        }
        if (armed != null && AutoplayPlanner.shouldBeginMix(remaining, overlap)) {
            beginMix(armed ?: return)
        }
    }

    private fun beginMix(index: Int) {
        val from = program
        val to = from.other()
        val item = sequence.getOrNull(index) ?: return
        val target = deck(to)
        if (target.trackId != item.trackId) {
            loadPrepared(to, item, byUser = false, autoStart = false)
        }
        setChannel(to, 1f, fromUser = false)
        transition = MixTransition(
            from = from,
            to = to,
            index = index,
            startedAt = SystemClock.elapsedRealtime(),
            durationMs = currentOverlap() * 1000L,
            fromCross = mixer.crossfader,
            toCross = if (to == DeckId.B) 1f else 0f,
        )
        if (!target.player.isPlaying && !target.pendingStart) {
            play(to, manual = false)
        }
        ensureTick()
    }

    private fun animateTransition() {
        val mix = transition ?: return
        if (mix.handedOff) return
        val elapsed = SystemClock.elapsedRealtime() - mix.startedAt
        val progress = (elapsed.toFloat() / mix.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        mixer = mixer.copy(crossfader = mix.fromCross + (mix.toCross - mix.fromCross) * progress)
        applyVolumes()
        if (progress >= 1f && !mix.persisted) {
            mixer = mixer.copy(crossfader = mix.toCross)
            applyVolumes()
            mix.persisted = true
            persistMixer()
        }
    }

    private fun handoff() {
        val mix = transition ?: return
        if (!mix.handedOff) {
            mix.handedOff = true
            persistMixer()
        }
    }

    private fun reloadCues(trackId: String) {
        scope.launch {
            val stored = library.cues(trackId)
            val slots = List(MixMath.MAX_CUES) { slot -> stored.firstOrNull { it.slot == slot }?.positionMs }
            val main = stored.firstOrNull { it.slot == CuePoints.MAIN_SLOT }?.positionMs ?: 0L
            if (deckA.trackId == trackId) {
                deckA.cues = slots
                deckA.cueMs = main
            }
            if (deckB.trackId == trackId) {
                deckB.cues = slots
                deckB.cueMs = main
            }
            publish()
        }
    }

    /**
     * With quantize on, the main cue follows the first kick.
     * A cue the user placed somewhere else is left alone.
     */
    private suspend fun ensureBeatCue(trackId: String, firstBeatMs: Long, previousFirstBeatMs: Long? = null) {
        if (!settings.snapshot().quantize) return
        val existing = library.cues(trackId).firstOrNull { it.slot == CuePoints.MAIN_SLOT }
        val followsGrid = existing == null || existing.positionMs == previousFirstBeatMs
        if (!followsGrid || existing?.positionMs == firstBeatMs) return
        library.putCue(trackId, CuePoints.MAIN_SLOT, firstBeatMs.coerceAtLeast(0L))
    }

    private fun canSync(deck: DeckPlayer, other: DeckPlayer): Boolean {
        return deck.trackId != null &&
            other.player.isPlaying &&
            deck.bpm != null &&
            other.bpm != null &&
            deck.firstBeatMs != null &&
            other.firstBeatMs != null
    }

    /**
     * How long a playing seek takes. The jump aims this far ahead of the other
     * deck so both reported positions land on the same beat. Tempo stays put.
     */
    private var seekLatencyMs = 50L

    /**
     * Jump onto the other deck's beat while both keep playing.
     * A normal playhead advance is not treated as the jump landing: only the
     * seek callback counts, and only once the reported position is actually there.
     */
    private fun rateHeard(deck: DeckPlayer): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        val position = deck.position()
        val elapsed = now - deck.rateSampleAt
        val delta = position - deck.rateSamplePos
        val heard = TempoMath.rateHeard(elapsed, delta, deck.tempo.rate)
        deck.rateSampleAt = now
        deck.rateSamplePos = position
        return heard
    }

    private fun seekInPhase(deck: DeckPlayer, other: DeckPlayer, attempt: Int = 0) {
        val token = ++deck.phaseToken
        deck.applyTempo()
        if (attempt == 0 && deck.player.isPlaying && !rateHeard(deck)) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (deck.rateWaitFrom == 0L) deck.rateWaitFrom = now
            if (!TempoMath.rateWaitExpired(deck.rateWaitFrom, now)) {
                handler.postDelayed({ seekInPhase(deck, other, 0) }, 100L)
                return
            }
        }
        deck.rateWaitFrom = 0L
        if (!canSync(deck, other)) {
            if (!deck.player.isPlaying) {
                deck.pendingStart = true
                deck.player.playWhenReady = true
                deck.player.play()
            }
            return
        }
        val slipNow = phaseSlip(deck, other)
        if (kotlin.math.abs(slipNow) <= 8L && deck.player.isPlaying) {
            publish()
            return
        }
        val lead = (seekLatencyMs * other.tempo.rate).toLong()
        val target = aligned(deck, other, other.position() + lead)
            .coerceIn(0L, deck.duration().coerceAtLeast(0L))
        var settled = false
        fun finish(near: Boolean) {
            if (settled || token != deck.phaseToken) return
            settled = true
            if (!other.player.isPlaying || deck.bpm == null || other.bpm == null) return
            deck.rateSampleAt = android.os.SystemClock.elapsedRealtime()
            deck.rateSamplePos = deck.position()
            fun residual(tries: Int) {
                if (token != deck.phaseToken) return
                val moving = tries > 0 && rateHeard(deck)
                if (!moving && tries < 6) {
                    handler.postDelayed({ residual(tries + 1) }, 100L)
                    return
                }
                val slip = phaseSlip(deck, other)
                android.util.Log.i(
                    "TEMPO5",
                    "seek attempt=${attempt + 1} near=$near slipMs=$slip target=$target " +
                        "pos=${deck.position()} other=${other.position()}",
                )
                if (near) seekLatencyMs = (lead + slip).coerceIn(0L, 180L)
                if (kotlin.math.abs(slip) > 8L && attempt < 3) {
                    seekInPhase(deck, other, attempt + 1)
                } else {
                    publish()
                }
            }
            residual(0)
        }
        deck.seekTo(target) {
            if (token != deck.phaseToken) return@seekTo
            fun confirm(tries: Int) {
                if (settled || token != deck.phaseToken) return
                val near = kotlin.math.abs(deck.position() - target) <= 35L
                if (!near && tries < 25) {
                    handler.postDelayed({ confirm(tries + 1) }, 8L)
                    return
                }
                finish(near)
            }
            confirm(0)
        }
        if (!deck.player.isPlaying) {
            deck.pendingStart = true
            deck.player.playWhenReady = true
            deck.player.play()
        }
        handler.postDelayed({
            if (!settled) finish(kotlin.math.abs(deck.position() - target) <= 35L)
        }, 400L)
    }

    private fun phaseSlip(deck: DeckPlayer, other: DeckPlayer): Long {
        return SyncMath.phaseSlipMs(
            thisPositionMs = deck.position(),
            thisFirstBeatMs = deck.firstBeatMs ?: 0L,
            thisBpm = deck.bpm ?: 0f,
            otherPositionMs = other.position(),
            otherFirstBeatMs = other.firstBeatMs ?: 0L,
            otherBpm = other.bpm ?: 0f,
            thisDurationMs = deck.duration(),
        )
    }

    private fun aligned(deck: DeckPlayer, other: DeckPlayer, otherPositionMs: Long = other.position()): Long {
        return SyncMath.alignedPositionMs(
            thisPositionMs = deck.position(),
            thisFirstBeatMs = deck.firstBeatMs ?: 0L,
            thisBpm = deck.bpm ?: 1f,
            otherPositionMs = otherPositionMs,
            otherFirstBeatMs = other.firstBeatMs ?: 0L,
            otherBpm = other.bpm ?: 1f,
            thisDurationMs = deck.duration(),
        )
    }

    /** Clock for cue and hot cue: the playing other deck, otherwise this deck's own grid. */
    private fun quantizeClock(deck: DeckPlayer): DeckPlayer? {
        if (!settings.snapshot().quantize) return null
        val other = deck(deck.id.other())
        if (!deck.player.isPlaying && !other.player.isPlaying) return null
        if (other.player.isPlaying && other.bpm != null && other.firstBeatMs != null) return other
        if (deck.player.isPlaying && deck.bpm != null && deck.firstBeatMs != null) return deck
        return null
    }

    private fun snapPosition(deck: DeckPlayer, positionMs: Long): Long {
        if (!settings.snapshot().quantize) return positionMs
        val bpm = deck.bpm ?: return positionMs
        val first = deck.firstBeatMs ?: return positionMs
        return TempoMath.snapToBeat(positionMs, first, bpm).coerceIn(0L, deck.duration())
    }

    /** Wait until the clock's next quantize line. Off, or no beat grid, means now. */
    private fun quantizeDelay(clock: DeckPlayer?): Long {
        val saved = settings.snapshot()
        if (!saved.quantize || clock == null) return 0L
        return SyncMath.millisUntilNextGrid(
            positionMs = clock.position(),
            firstBeatMs = clock.firstBeatMs ?: 0L,
            bpm = clock.bpm ?: 0f,
            remainingMs = clock.remaining(),
            beats = saved.quantizeStep.beats,
        )
    }

    private fun runOnGrid(deck: DeckPlayer, delayMs: Long, block: () -> Unit) {
        val previous = if (deck.id == DeckId.A) gridA else gridB
        if (previous != null) handler.removeCallbacks(previous)
        val runnable = Runnable {
            if (deck.id == DeckId.A) gridA = null else gridB = null
            block()
        }
        if (deck.id == DeckId.A) gridA = runnable else gridB = runnable
        if (delayMs <= 0L) runnable.run() else handler.postDelayed(runnable, delayMs)
    }

    private fun applyDeckEq(deckId: DeckId) {
        val deck = deck(deckId)
        if (deckId == DeckId.A) {
            deck.applyEq(mixer.eqHiA, mixer.eqMidA, mixer.eqLowA)
        } else {
            deck.applyEq(mixer.eqHiB, mixer.eqMidB, mixer.eqLowB)
        }
    }

    private fun applyVolumes() {
        applyDeckVolume(DeckId.A)
        applyDeckVolume(DeckId.B)
    }

    private fun applyDeckVolume(deckId: DeckId) {
        val deck = deck(deckId)
        val gain = if (gainAuto(deckId)) {
            deck.autoGainLinear.coerceIn(0f, 4f)
        } else {
            MixMath.knobToLinear(gainKnob(deckId)).coerceIn(0.25f, 4f)
        }
        val channel = if (deckId == DeckId.A) mixer.channelA else mixer.channelB
        val cross = MixMath.crossfadeGain(
            deckId == DeckId.A,
            mixer.crossfader,
            settings.snapshot().crossfaderCurve,
        )
        val stage = (
            channel.coerceIn(0f, 1f) *
                cross.coerceIn(0f, 1f) *
                digitalMaster().coerceIn(0f, 1f)
            ).coerceIn(0f, 1f)
        deck.setTrimGain(gain)
        deck.setStageGain(stage)
    }

    /** When Master drives tablet volume, keep the app path at unity to avoid double attenuation. */
    private fun digitalMaster(): Float =
        if (settings.snapshot().masterControlsSystemVolume) 1f else mixer.master

    private fun systemVolumeFraction(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max).coerceIn(0f, 1f)
    }

    private fun applySystemVolume(master: Float) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (master.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
        if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == target) return
        writingSystemVolume = true
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
        // Broadcast may arrive after setStreamVolume returns; clear on the next loop turn.
        handler.post { writingSystemVolume = false }
    }

    private fun assignAutoGain(deck: DeckPlayer, rms: Float, peak: Float?) {
        deck.rms = rms
        deck.peak = peak
        applyPeakAwareGain(deck)
    }

    private fun onDeckNativeLoaded(deckId: DeckId) {
        maybeFinishAutoGain(deckId)
    }

    /**
     * Native scan peak is ready after load. Persist it, recompute trim, then
     * allow play. Until both library RMS and the native peak are in, play waits.
     */
    private fun maybeFinishAutoGain(deckId: DeckId) {
        val deck = deck(deckId)
        if (!deck.libraryGainReady || !deck.mediaReady) return
        applyNativePeak(deck)
        if (gainAuto(deckId)) applyPeakAwareGain(deck)
        deck.autoGainSettled = true
        applyVolumes()
        val start = deck.playWhenGainReady
        val manual = deck.playWhenGainReadyManual
        deck.playWhenGainReady = false
        publish()
        if (start) play(deckId, manual)
    }

    private fun applyNativePeak(deck: DeckPlayer) {
        val nativePeak = deck.nativePeakLinear() ?: return
        deck.peak = nativePeak
        val trackId = deck.trackId ?: return
        scope.launch { library.storeNativePeak(trackId, nativePeak) }
    }

    private fun refreshAutoGain(deckId: DeckId, force: Boolean = false) {
        if (!gainAuto(deckId)) return
        val deck = deck(deckId)
        if (!force && gainHeld(deck)) return
        applyPeakAwareGain(deck)
    }

    private fun applyPeakAwareGain(deck: DeckPlayer) {
        val loudness = MixMath.autoGainLinear(deck.rms, autoGainDb)
        val limited = MixMath.peakAwareTrim(loudness, deck.peak, autoGainOn = true)
        deck.autoGainLinear = limited.trim
        deck.peakCapped = limited.peakCapped
    }

    /** Analysis finishing mid-song must not move the gain. A Settings change still may. */
    private fun gainHeld(deck: DeckPlayer): Boolean =
        deck.player.isPlaying || deck.pendingStart || deck.playWhenGainReady

    private fun loadWaveform(trackId: String): Waveform? {
        val wave = WaveformStore.load(app, trackId)
        if (wave == null) library.requestAnalysis(trackId)
        return wave
    }

    private fun meterBar(deckId: DeckId): Float {
        val deck = deck(deckId)
        if (deck.trackId == null || !deck.player.isPlaying) return 0f
        return MixMath.meterFromAmplitude(deck.liveRms())
    }

    private fun displayedGain(deckId: DeckId): Float {
        val deck = deck(deckId)
        return if (gainAuto(deckId)) MixMath.linearToKnob(deck.autoGainLinear) else gainKnob(deckId)
    }

    private fun gainAuto(deckId: DeckId) = if (deckId == DeckId.A) mixer.gainAutoA else mixer.gainAutoB

    private fun gainKnob(deckId: DeckId) = if (deckId == DeckId.A) mixer.gainKnobA else mixer.gainKnobB

    private fun currentAutomix(): Boolean = when (mode) {
        PlayMode.PLAYLIST -> playlistAutoMix
        PlayMode.QUEUE -> queueAutoMix
        PlayMode.MANUAL -> false
    }

    private fun currentOverlap(): Int = when (mode) {
        PlayMode.QUEUE -> queueOverlap
        else -> playlistOverlap
    }

    private fun anyPlaying(): Boolean =
        deckA.player.isPlaying || deckB.player.isPlaying || deckA.pendingStart || deckB.pendingStart

    private fun isActive(): Boolean = anyPlaying() || transition != null

    private fun ensureTick() {
        if (!ticking && isActive()) {
            ticking = true
            handler.post(tick)
        }
    }

    private fun requestFocus() {
        runCatching { audioManager.requestAudioFocus(focusRequest) }
    }

    private fun persistMixer() {
        settings.setMixer(mixer)
    }

    private fun deck(id: DeckId): DeckPlayer = if (id == DeckId.A) deckA else deckB

    private fun publish() {
        val snapshot = toUi()
        uiFlow.value = snapshot
        val audible = snapshot.deckA.playing || snapshot.deckB.playing ||
            snapshot.deckA.pendingStart || snapshot.deckB.pendingStart
        val background = settings.snapshot().runInBackground
        if (audible && background && !serviceNeeded) {
            serviceNeeded = true
            ContextCompat.startForegroundService(app, Intent(app, PlaybackService::class.java))
        }
        if (!audible || !background) serviceNeeded = false
        listeners.forEach { it(snapshot) }
    }

    private fun toUi(): EngineUi {
        val meterA = meterBar(DeckId.A)
        val meterB = meterBar(DeckId.B)
        val curve = settings.snapshot().crossfaderCurve
        val masterA = meterA * mixer.channelA * MixMath.crossfadeGain(true, mixer.crossfader, curve) * mixer.master
        val masterB = meterB * mixer.channelB * MixMath.crossfadeGain(false, mixer.crossfader, curve) * mixer.master
        return EngineUi(
            deckA = deckUi(deckA),
            deckB = deckUi(deckB),
            mode = mode,
            view = view,
            playlistAutoMix = playlistAutoMix,
            queueAutoMix = queueAutoMix,
            playlistLoop = playlistLoop,
            playlistOverlap = playlistOverlap,
            queueOverlap = queueOverlap,
            autoSync = autoSync,
            mixer = mixer,
            meterA = meterA,
            meterB = meterB,
            masterMeter = max(masterA, masterB).coerceIn(0f, 1f),
            displayedGainA = displayedGain(DeckId.A),
            displayedGainB = displayedGain(DeckId.B),
            status = status(),
            banner = banner,
        )
    }

    private fun deckUi(deck: DeckPlayer): DeckUi {
        val other = deck(deck.id.other())
        return DeckUi(
            id = deck.id,
            trackId = deck.trackId,
            empty = deck.trackId == null,
            title = deck.title,
            artist = deck.artist,
            positionMs = deck.position(),
            durationMs = deck.duration(),
            bpm = deck.bpm,
            firstBeatMs = deck.firstBeatMs,
            playing = deck.player.isPlaying,
            pendingStart = deck.pendingStart,
            cues = deck.cues,
            cueMs = deck.cueMs,
            waveform = deck.waveform,
            syncEnabled = canSync(deck, other),
            tempoStable = deck.tempoStable,
            downbeatBeatIndex = deck.downbeatBeatIndex,
            gridLocked = deck.gridLocked,
            anchor = deck.anchor,
            rate = deck.tempo.rate,
            tempoRange = deck.tempo.range,
            masterTempo = deck.tempo.masterTempo,
            syncLocked = deck.tempo.syncLocked,
            effectiveBpm = deck.tempo.effectiveBpm(deck.bpm),
            peakCapped = deck.peakCapped,
            sourceLost = deck.sourceLost(),
            sourceLostReason = deck.sourceLostReason(),
        )
    }

    private fun status(): StatusInfo {
        if (mode == PlayMode.MANUAL) {
            return StatusInfo(PlayMode.MANUAL, null, null, null, false, false)
        }
        if (mode == PlayMode.PLAYLIST && activePlaylistId == null) {
            return StatusInfo(PlayMode.PLAYLIST, null, null, null, true, false)
        }
        val progress = sequenceProgress()
        if (sequence.isEmpty() || sequence.none { it.available }) {
            return StatusInfo(
                mode,
                activePlaylistName,
                null,
                null,
                false,
                true,
                totalCount = progress.total,
                playedCount = progress.played,
                remainingCount = progress.remaining,
            )
        }
        val next = nextInSequence()
        val nextTitle = next?.let { sequence[it].title }
        val countdown = if (
            deck(program).player.isPlaying &&
            currentAutomix() &&
            currentOverlap() > 0 &&
            next != null
        ) {
            (deck(program).remaining() - currentOverlap() * 1000L).coerceAtLeast(0L)
        } else {
            null
        }
        return StatusInfo(
            mode,
            activePlaylistName,
            nextTitle,
            countdown,
            false,
            false,
            totalCount = progress.total,
            playedCount = progress.played,
            remainingCount = progress.remaining,
        )
    }

    private fun nextInSequence(): Int? =
        AutoplayPlanner.nextPlayable(
            available = sequence.map { it.available },
            after = cursor,
            loop = mode == PlayMode.PLAYLIST && playlistLoop,
        )

    /** Total · played through current (inclusive) · still after current. */
    private fun sequenceProgress(): TripleCounts {
        val total = sequence.size
        val played = if (cursor < 0) 0 else (cursor + 1).coerceAtMost(total)
        val remaining = (total - played).coerceAtLeast(0)
        return TripleCounts(total, played, remaining)
    }

    private data class TripleCounts(val total: Int, val played: Int, val remaining: Int)

    private fun noteAutomaticLoad(item: Seq) {
        val place = when (sequenceKind) {
            PlayMode.PLAYLIST -> activePlaylistId?.let { LoadPlace.Playlist(it, item.entryId) }
            PlayMode.QUEUE -> LoadPlace.Queue(item.entryId)
            else -> null
        }
        if (place != null) loadPlaceFlow.value = place
    }

    private fun ResolvedEntry.toSeq() = Seq(
        entryId = entryId,
        trackId = trackId,
        title = title,
        artist = artist,
        durationMs = durationMs,
        playUri = playUri,
        available = available,
    )

    private fun emptyUi(): EngineUi {
        val mixer = MixerState()
        val empty = DeckUi(
            id = DeckId.A,
            trackId = null,
            empty = true,
            title = "",
            artist = "",
            positionMs = 0,
            durationMs = 0,
            bpm = null,
            firstBeatMs = null,
            playing = false,
            pendingStart = false,
            cues = List(MixMath.MAX_CUES) { null },
            cueMs = 0L,
            waveform = null,
            syncEnabled = false,
        )
        return EngineUi(
            deckA = empty,
            deckB = empty.copy(id = DeckId.B),
            mode = PlayMode.MANUAL,
            view = DeckView.WAVEFORM,
            playlistAutoMix = false,
            queueAutoMix = false,
            playlistOverlap = MixMath.DEFAULT_OVERLAP,
            queueOverlap = MixMath.DEFAULT_OVERLAP,
            autoSync = false,
            mixer = mixer,
            meterA = 0f,
            meterB = 0f,
            masterMeter = 0f,
            displayedGainA = 0.5f,
            displayedGainB = 0.5f,
            status = StatusInfo(PlayMode.MANUAL, null, null, null, false, false),
            banner = null,
        )
    }

    private data class Seq(
        val entryId: String,
        val trackId: String,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val playUri: String?,
        val available: Boolean,
    )

    private data class MixTransition(
        val from: DeckId,
        val to: DeckId,
        val index: Int,
        val startedAt: Long,
        val durationMs: Long,
        val fromCross: Float,
        val toCross: Float,
        var handedOff: Boolean = false,
        var persisted: Boolean = false,
    )

    companion object {
        private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    }
}

internal data class SyncProbeSample(
    val leaderPos: Long,
    val followerPos: Long,
    val leaderSpeed: Float,
    val followerSpeed: Float,
    val leaderRate: Double,
    val followerRate: Double,
    val syncLocked: Boolean,
    val nudging: Boolean,
    val heardSlip: Double,
)

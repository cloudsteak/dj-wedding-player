package app.weddingcue.engine

import app.weddingcue.model.DeckId
import app.weddingcue.model.DeckView
import app.weddingcue.model.MixerState
import app.weddingcue.model.PlayMode
import app.weddingcue.model.Waveform

data class PositionAnchor(
    val positionMs: Double,
    val atNanos: Long,
    val rate: Double,
    val playing: Boolean,
)

data class DeckUi(
    val id: DeckId,
    val trackId: String? = null,
    val empty: Boolean,
    val title: String,
    val artist: String,
    val positionMs: Long,
    val durationMs: Long,
    val bpm: Float?,
    val firstBeatMs: Long?,
    val playing: Boolean,
    val pendingStart: Boolean,
    val cues: List<Long?>,
    val cueMs: Long,
    val waveform: Waveform?,
    val syncEnabled: Boolean,
    val tempoStable: Boolean = true,
    val downbeatBeatIndex: Int = 0,
    val gridLocked: Boolean = false,
    val anchor: PositionAnchor = PositionAnchor(0.0, 0L, 1.0, false),
    val rate: Double = 1.0,
    val tempoRange: TempoRange = TempoRange.R10,
    val masterTempo: Boolean = true,
    val syncLocked: Boolean = false,
    val effectiveBpm: Double? = null,
    val peakCapped: Boolean = false,
    val sourceLost: Boolean = false,
    val sourceLostReason: Int = 0,
)

data class StatusInfo(
    val mode: PlayMode,
    val playlistName: String?,
    val nextTitle: String?,
    val overlapCountdownMs: Long?,
    val needsPlaylist: Boolean,
    val emptyCollection: Boolean,
    /** Full list size · through current (incl.) · still after current. */
    val totalCount: Int = 0,
    val playedCount: Int = 0,
    val remainingCount: Int = 0,
)

data class EngineUi(
    val deckA: DeckUi,
    val deckB: DeckUi,
    val mode: PlayMode,
    val view: DeckView,
    val playlistAutoMix: Boolean,
    val queueAutoMix: Boolean,
    val playlistLoop: Boolean = false,
    val playlistOverlap: Int,
    val queueOverlap: Int,
    val autoSync: Boolean,
    val mixer: MixerState,
    val meterA: Float,
    val meterB: Float,
    val masterMeter: Float,
    val displayedGainA: Float,
    val displayedGainB: Float,
    val status: StatusInfo,
    val banner: String?,
)

package app.weddingcue.midi

import app.weddingcue.model.DeckId
import app.weddingcue.model.EqBand

/**
 * Pioneer DJ FLX-2 MIDI map (AlphaTheta DDJ-FLX2 message list).
 *
 * The tempo fader is 14-bit. The jog wheel bends the tempo instead of seeking.
 * The pitch wheel and pad notes outside the eight hot cues produce no action.
 */
sealed interface MidiAction {
    data class PlayPause(val deck: DeckId) : MidiAction
    data class Cue(val deck: DeckId, val slot: Int, val shift: Boolean) : MidiAction
    data class TransportCue(val deck: DeckId, val down: Boolean) : MidiAction
    data class Sync(val deck: DeckId) : MidiAction
    data class Seek(val deck: DeckId, val steps: Int) : MidiAction
    data class Jog(val deck: DeckId, val steps: Int) : MidiAction
    data class Tempo(val deck: DeckId, val normalized: Double) : MidiAction
    data class Eq(val deck: DeckId, val band: EqBand, val value: Float) : MidiAction
    data class Channel(val deck: DeckId, val value: Float) : MidiAction
    data class Crossfader(val value: Float) : MidiAction
    data class Gain(val deck: DeckId, val value: Float) : MidiAction
}

class Flx2Decoder {
    private val msb = HashMap<Int, Int>()
    private val shift = booleanArrayOf(false, false)
    private val tempoPending = booleanArrayOf(false, false)

    fun decode(status: Int, data1: Int, data2: Int): List<MidiAction> {
        val command = status and 0xF0
        val channel = status and 0x0F
        if (command == 0xE0) return emptyList()
        if (command == 0x80 || (command == 0x90 && data2 == 0)) {
            return noteOff(channel, data1)
        }
        if (command == 0x90) return noteOn(channel, data1)
        if (command == 0xB0) return control(channel, data1, data2)
        return emptyList()
    }

    private fun noteOff(channel: Int, note: Int): List<MidiAction> {
        if (note == NOTE_SHIFT) {
            if (channel == 0) shift[0] = false
            if (channel == 1) shift[1] = false
        }
        if ((channel == 0 || channel == 1) && note == NOTE_CUE) {
            val deck = if (channel == 0) DeckId.A else DeckId.B
            return listOf(MidiAction.TransportCue(deck, down = false))
        }
        return emptyList()
    }

    private fun noteOn(channel: Int, note: Int): List<MidiAction> {
        if (note == NOTE_SHIFT && (channel == 0 || channel == 1)) {
            shift[channel] = true
            return emptyList()
        }
        val deck = deckForChannel(channel) ?: return emptyList()
        if (channel == 0 || channel == 1) {
            return when (note) {
                NOTE_PLAY -> listOf(MidiAction.PlayPause(deck))
                NOTE_CUE -> listOf(MidiAction.TransportCue(deck, down = true))
                NOTE_SYNC -> listOf(MidiAction.Sync(deck))
                else -> emptyList()
            }
        }
        if ((channel == CH_PADS_A || channel == CH_PADS_B) && note in 0..7) {
            val padDeck = if (channel == CH_PADS_A) DeckId.A else DeckId.B
            return listOf(MidiAction.Cue(padDeck, note, shift[if (padDeck == DeckId.A) 0 else 1]))
        }
        return emptyList()
    }

    private fun control(channel: Int, cc: Int, value: Int): List<MidiAction> {
        if (cc == CC_TEMPO_MSB || cc == CC_TEMPO_LSB) return tempo(channel, cc, value)
        val deck = deckForChannel(channel)
        if (deck != null && (cc == CC_JOG_PLATTER || cc == CC_JOG_WHEEL)) {
            val steps = value - 0x40
            if (steps == 0) return emptyList()
            return listOf(MidiAction.Jog(deck, steps))
        }
        if (deck != null && (channel == 0 || channel == 1)) {
            bandFor(cc)?.let { band ->
                return listOf(MidiAction.Eq(deck, band, bipolar(fraction(cc, value))))
            }
            if (cc == CC_FADER_MSB || cc == CC_FADER_LSB) {
                return listOf(MidiAction.Channel(deck, fraction(cc, value)))
            }
        }
        if (channel == CH_GLOBAL) {
            when (cc) {
                CC_CROSS_MSB, CC_CROSS_LSB ->
                    return listOf(MidiAction.Crossfader(fraction(cc, value)))
                CC_CFX_A_MSB, CC_CFX_A_LSB ->
                    return listOf(MidiAction.Gain(DeckId.A, fraction(cc, value)))
                CC_CFX_B_MSB, CC_CFX_B_LSB ->
                    return listOf(MidiAction.Gain(DeckId.B, fraction(cc, value)))
            }
        }
        return emptyList()
    }

    /** LSB missing for 20 ms: the caller emits this with the stored MSB and LSB 0. */
    fun expireTempo(): List<MidiAction> {
        val out = ArrayList<MidiAction>()
        for (index in 0..1) {
            if (!tempoPending[index]) continue
            tempoPending[index] = false
            val deck = if (index == 0) DeckId.A else DeckId.B
            val high = msb[tempoKey(index)] ?: 0
            out += MidiAction.Tempo(deck, app.weddingcue.engine.TempoMath.faderNormalized(high, 0, invert = false))
        }
        return out
    }

    private fun tempo(channel: Int, cc: Int, value: Int): List<MidiAction> {
        val deck = deckForChannel(channel) ?: return emptyList()
        val index = if (deck == DeckId.A) 0 else 1
        if (cc == CC_TEMPO_MSB) {
            msb[tempoKey(index)] = value
            tempoPending[index] = true
            return emptyList()
        }
        tempoPending[index] = false
        val high = msb[tempoKey(index)] ?: 0
        return listOf(
            MidiAction.Tempo(
                deck,
                app.weddingcue.engine.TempoMath.faderNormalized(high, value, invert = false),
            ),
        )
    }

    private fun tempoKey(index: Int): Int = 100 + index

    private fun fraction(cc: Int, value: Int): Float {
        val isLsb = cc in LSB_CODES
        val pair = ccPair(cc)
        if (!isLsb) {
            msb[pair] = value
            return (value / 127f).coerceIn(0f, 1f)
        }
        val high = msb[pair] ?: return (value / 127f).coerceIn(0f, 1f)
        val combined = (high shl 7) or value
        return (combined / 16383f).coerceIn(0f, 1f)
    }

    private fun bipolar(fraction: Float): Float = (fraction * 2f - 1f).coerceIn(-1f, 1f)

    private fun deckForChannel(channel: Int): DeckId? = when (channel) {
        0, CH_PADS_A -> DeckId.A
        1, CH_PADS_B -> DeckId.B
        else -> null
    }

    private fun bandFor(cc: Int): EqBand? = when (cc) {
        CC_HI_MSB, CC_HI_LSB -> EqBand.HI
        CC_MID_MSB, CC_MID_LSB -> EqBand.MID
        CC_LOW_MSB, CC_LOW_LSB -> EqBand.LOW
        else -> null
    }

    private fun ccPair(cc: Int): Int = when (cc) {
        CC_HI_MSB, CC_HI_LSB -> 1
        CC_MID_MSB, CC_MID_LSB -> 2
        CC_LOW_MSB, CC_LOW_LSB -> 3
        CC_FADER_MSB, CC_FADER_LSB -> 4
        CC_CROSS_MSB, CC_CROSS_LSB -> 5
        CC_CFX_A_MSB, CC_CFX_A_LSB -> 6
        CC_CFX_B_MSB, CC_CFX_B_LSB -> 7
        else -> cc
    }

    companion object {
        private const val CH_GLOBAL = 6
        private const val CH_PADS_A = 7
        private const val CH_PADS_B = 9

        private const val NOTE_PLAY = 0x0B
        private const val NOTE_CUE = 0x0C
        private const val NOTE_SYNC = 0x2A
        private const val NOTE_SHIFT = 0x3F

        private const val CC_TEMPO_MSB = 0x00
        private const val CC_TEMPO_LSB = 0x20
        private const val CC_JOG_WHEEL = 0x21
        private const val CC_JOG_PLATTER = 0x22
        private const val CC_HI_MSB = 0x07
        private const val CC_HI_LSB = 0x27
        private const val CC_MID_MSB = 0x0B
        private const val CC_MID_LSB = 0x2B
        private const val CC_LOW_MSB = 0x0F
        private const val CC_LOW_LSB = 0x2F
        private const val CC_FADER_MSB = 0x13
        private const val CC_FADER_LSB = 0x33
        private const val CC_CFX_A_MSB = 0x17
        private const val CC_CFX_A_LSB = 0x37
        private const val CC_CFX_B_MSB = 0x18
        private const val CC_CFX_B_LSB = 0x38
        private const val CC_CROSS_MSB = 0x1F
        private const val CC_CROSS_LSB = 0x3F

        private val LSB_CODES = setOf(
            CC_TEMPO_LSB,
            CC_HI_LSB,
            CC_MID_LSB,
            CC_LOW_LSB,
            CC_FADER_LSB,
            CC_CFX_A_LSB,
            CC_CFX_B_LSB,
            CC_CROSS_LSB,
        )
    }
}

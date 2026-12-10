package app.weddingcue.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import app.weddingcue.engine.MixMath
import app.weddingcue.model.CrossfaderCurve
import app.weddingcue.model.DeckPalette
import app.weddingcue.model.KeyNotation
import app.weddingcue.model.MixerState
import app.weddingcue.model.OutputKind
import app.weddingcue.model.QuantizeStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

data class PersistedSettings(
    val language: String,
    val darkTheme: Boolean,
    val keepAwake: Boolean,
    val runInBackground: Boolean = true,
    val outputKind: OutputKind,
    val outputDeviceId: Int,
    val autoSync: Boolean,
    val playlistAutoMix: Boolean,
    val queueAutoMix: Boolean,
    val playlistLoop: Boolean = false,
    val playlistOverlap: Int,
    val queueOverlap: Int,
    val autoGainDb: Int = MixMath.DEFAULT_AUTO_GAIN_DB,
    val smartCue: Boolean = false,
    val gateCue: Boolean = false,
    val quantize: Boolean = true,
    val quantizeStep: QuantizeStep = QuantizeStep.BEAT,
    val isolator: Boolean = false,
    val masterControlsSystemVolume: Boolean = false,
    val mixer: MixerState,
    val deckColorA: Int = DeckPalette.DEFAULT_A,
    val deckColorB: Int = DeckPalette.DEFAULT_B,
    val ejectLock: Boolean = true,
    val keyNotation: KeyNotation = KeyNotation.CAMELOT,
    val crossfaderCurve: CrossfaderCurve = CrossfaderCurve.SLOW_FADE,
) {
    companion object {
        fun factory(language: String = "system"): PersistedSettings = PersistedSettings(
            language = language,
            darkTheme = true,
            keepAwake = false,
            runInBackground = true,
            outputKind = OutputKind.TABLET,
            outputDeviceId = -1,
            autoSync = false,
            playlistAutoMix = false,
            queueAutoMix = false,
            playlistLoop = false,
            playlistOverlap = MixMath.DEFAULT_OVERLAP,
            queueOverlap = MixMath.DEFAULT_OVERLAP,
            autoGainDb = MixMath.DEFAULT_AUTO_GAIN_DB,
            smartCue = false,
            gateCue = false,
            quantize = true,
            quantizeStep = QuantizeStep.BEAT,
            isolator = false,
            masterControlsSystemVolume = false,
            mixer = MixerState(),
            deckColorA = DeckPalette.DEFAULT_A,
            deckColorB = DeckPalette.DEFAULT_B,
            ejectLock = true,
            keyNotation = KeyNotation.CAMELOT,
            crossfaderCurve = CrossfaderCurve.SLOW_FADE,
        )
    }
}

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("weddingcue", Context.MODE_PRIVATE)
    private val stateFlow = MutableStateFlow(read())
    val state: StateFlow<PersistedSettings> = stateFlow

    init {
        if (!prefs.contains(KEY_LANG)) {
            val system = Locale.getDefault().language
            val tag = if (system == "hu" || system == "en") "system" else "hu"
            prefs.edit().putString(KEY_LANG, tag).apply()
            if (tag == "hu") applyLanguage("hu")
        } else {
            applyLanguage(prefs.getString(KEY_LANG, "system") ?: "system")
        }
        stateFlow.value = read()
    }

    fun snapshot(): PersistedSettings = stateFlow.value

    fun setLanguage(tag: String) {
        prefs.edit().putString(KEY_LANG, tag).apply()
        applyLanguage(tag)
        emit()
    }

    fun setDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean(KEY_DARK, dark).apply()
        emit()
    }

    fun setKeepAwake(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AWAKE, enabled).apply()
        emit()
    }

    fun setRunInBackground(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BACKGROUND, enabled).apply()
        emit()
    }

    fun setOutput(kind: OutputKind, deviceId: Int) {
        prefs.edit()
            .putString(KEY_OUTPUT, kind.name)
            .putInt(KEY_OUTPUT_ID, deviceId)
            .apply()
        emit()
    }

    fun setAutoSync(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SYNC, enabled).apply()
        emit()
    }

    fun setPlaylistAutoMix(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PL_MIX, enabled).apply()
        emit()
    }

    fun setQueueAutoMix(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_Q_MIX, enabled).apply()
        emit()
    }

    fun setPlaylistLoop(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PL_LOOP, enabled).apply()
        emit()
    }

    fun setPlaylistOverlap(seconds: Int) {
        prefs.edit().putInt(KEY_PL_OVERLAP, MixMath.clampOverlap(seconds)).apply()
        emit()
    }

    fun setQueueOverlap(seconds: Int) {
        prefs.edit().putInt(KEY_Q_OVERLAP, MixMath.clampOverlap(seconds)).apply()
        emit()
    }

    fun setAutoGainDb(db: Int) {
        prefs.edit().putInt(KEY_AUTO_GAIN_DB, MixMath.clampAutoGainDb(db)).apply()
        emit()
    }

    fun setSmartCue(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SMART_CUE, enabled).apply()
        emit()
    }

    fun setGateCue(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GATE_CUE, enabled).apply()
        emit()
    }

    fun setQuantize(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_QUANTIZE, enabled).apply()
        emit()
    }

    fun setQuantizeStep(step: QuantizeStep) {
        prefs.edit().putString(KEY_QUANTIZE_STEP, step.name).apply()
        emit()
    }

    fun setIsolator(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ISOLATOR, enabled).apply()
        emit()
    }

    fun setMasterControlsSystemVolume(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MASTER_SYSTEM_VOLUME, enabled).apply()
        emit()
    }

    fun setDeckColorA(color: Int) {
        prefs.edit().putInt(KEY_COLOR_A, color).apply()
        emit()
    }

    fun setDeckColorB(color: Int) {
        prefs.edit().putInt(KEY_COLOR_B, color).apply()
        emit()
    }

    fun setEjectLock(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_EJECT_LOCK, enabled).apply()
        emit()
    }

    fun setKeyNotation(notation: KeyNotation) {
        prefs.edit().putString(KEY_NOTATION, notation.name).apply()
        emit()
    }

    fun setCrossfaderCurve(curve: CrossfaderCurve) {
        prefs.edit().putString(KEY_CROSS_CURVE, curve.name).apply()
        emit()
    }

    fun replace(saved: PersistedSettings) {
        val mixer = saved.mixer
        prefs.edit()
            .putString(KEY_LANG, saved.language)
            .putBoolean(KEY_DARK, saved.darkTheme)
            .putBoolean(KEY_AWAKE, saved.keepAwake)
            .putBoolean(KEY_BACKGROUND, saved.runInBackground)
            .putString(KEY_OUTPUT, saved.outputKind.name)
            .putInt(KEY_OUTPUT_ID, saved.outputDeviceId)
            .putBoolean(KEY_AUTO_SYNC, saved.autoSync)
            .putBoolean(KEY_PL_MIX, saved.playlistAutoMix)
            .putBoolean(KEY_Q_MIX, saved.queueAutoMix)
            .putBoolean(KEY_PL_LOOP, saved.playlistLoop)
            .putInt(KEY_PL_OVERLAP, MixMath.clampOverlap(saved.playlistOverlap))
            .putInt(KEY_Q_OVERLAP, MixMath.clampOverlap(saved.queueOverlap))
            .putInt(KEY_AUTO_GAIN_DB, MixMath.clampAutoGainDb(saved.autoGainDb))
            .putBoolean(KEY_SMART_CUE, saved.smartCue)
            .putBoolean(KEY_GATE_CUE, saved.gateCue)
            .putBoolean(KEY_QUANTIZE, saved.quantize)
            .putString(KEY_QUANTIZE_STEP, saved.quantizeStep.name)
            .putBoolean(KEY_ISOLATOR, saved.isolator)
            .putBoolean(KEY_MASTER_SYSTEM_VOLUME, saved.masterControlsSystemVolume)
            .putInt(KEY_COLOR_A, saved.deckColorA)
            .putInt(KEY_COLOR_B, saved.deckColorB)
            .putBoolean(KEY_EJECT_LOCK, saved.ejectLock)
            .putString(KEY_NOTATION, saved.keyNotation.name)
            .putString(KEY_CROSS_CURVE, saved.crossfaderCurve.name)
            .putBoolean(KEY_GAIN_AUTO_A, mixer.gainAutoA)
            .putBoolean(KEY_GAIN_AUTO_B, mixer.gainAutoB)
            .putFloat(KEY_GAIN_A, mixer.gainKnobA)
            .putFloat(KEY_GAIN_B, mixer.gainKnobB)
            .putFloat(KEY_HI_A, mixer.eqHiA)
            .putFloat(KEY_MID_A, mixer.eqMidA)
            .putFloat(KEY_LOW_A, mixer.eqLowA)
            .putFloat(KEY_HI_B, mixer.eqHiB)
            .putFloat(KEY_MID_B, mixer.eqMidB)
            .putFloat(KEY_LOW_B, mixer.eqLowB)
            .putFloat(KEY_CH_A, mixer.channelA)
            .putFloat(KEY_CH_B, mixer.channelB)
            .putFloat(KEY_CROSS, mixer.crossfader)
            .putFloat(KEY_MASTER, mixer.master)
            .apply()
        applyLanguage(saved.language)
        emit()
    }

    fun setMixer(mixer: MixerState) {
        prefs.edit()
            .putBoolean(KEY_GAIN_AUTO_A, mixer.gainAutoA)
            .putBoolean(KEY_GAIN_AUTO_B, mixer.gainAutoB)
            .putFloat(KEY_GAIN_A, mixer.gainKnobA)
            .putFloat(KEY_GAIN_B, mixer.gainKnobB)
            .putFloat(KEY_HI_A, mixer.eqHiA)
            .putFloat(KEY_MID_A, mixer.eqMidA)
            .putFloat(KEY_LOW_A, mixer.eqLowA)
            .putFloat(KEY_HI_B, mixer.eqHiB)
            .putFloat(KEY_MID_B, mixer.eqMidB)
            .putFloat(KEY_LOW_B, mixer.eqLowB)
            .putFloat(KEY_CH_A, mixer.channelA)
            .putFloat(KEY_CH_B, mixer.channelB)
            .putFloat(KEY_CROSS, mixer.crossfader)
            .putFloat(KEY_MASTER, mixer.master)
            .apply()
        emit()
    }

    private fun emit() {
        stateFlow.value = read()
    }

    private fun read(): PersistedSettings {
        val mixer = MixerState(
            gainAutoA = prefs.getBoolean(KEY_GAIN_AUTO_A, true),
            gainAutoB = prefs.getBoolean(KEY_GAIN_AUTO_B, true),
            gainKnobA = prefs.getFloat(KEY_GAIN_A, 0.5f),
            gainKnobB = prefs.getFloat(KEY_GAIN_B, 0.5f),
            eqHiA = prefs.getFloat(KEY_HI_A, 0f),
            eqMidA = prefs.getFloat(KEY_MID_A, 0f),
            eqLowA = prefs.getFloat(KEY_LOW_A, 0f),
            eqHiB = prefs.getFloat(KEY_HI_B, 0f),
            eqMidB = prefs.getFloat(KEY_MID_B, 0f),
            eqLowB = prefs.getFloat(KEY_LOW_B, 0f),
            channelA = prefs.getFloat(KEY_CH_A, 1f),
            channelB = prefs.getFloat(KEY_CH_B, 1f),
            crossfader = prefs.getFloat(KEY_CROSS, 0.5f),
            master = prefs.getFloat(KEY_MASTER, MixMath.DEFAULT_MASTER),
        )
        val storedKind = prefs.getString(KEY_OUTPUT, OutputKind.TABLET.name)
        val kind = OutputKind.entries.firstOrNull { it.name == storedKind } ?: OutputKind.TABLET
        return PersistedSettings(
            language = prefs.getString(KEY_LANG, "system") ?: "system",
            darkTheme = prefs.getBoolean(KEY_DARK, true),
            keepAwake = prefs.getBoolean(KEY_AWAKE, false),
            runInBackground = prefs.getBoolean(KEY_BACKGROUND, true),
            outputKind = kind,
            outputDeviceId = prefs.getInt(KEY_OUTPUT_ID, -1),
            autoSync = prefs.getBoolean(KEY_AUTO_SYNC, false),
            playlistAutoMix = prefs.getBoolean(KEY_PL_MIX, false),
            queueAutoMix = prefs.getBoolean(KEY_Q_MIX, false),
            playlistLoop = prefs.getBoolean(KEY_PL_LOOP, false),
            playlistOverlap = MixMath.clampOverlap(prefs.getInt(KEY_PL_OVERLAP, MixMath.DEFAULT_OVERLAP)),
            queueOverlap = MixMath.clampOverlap(prefs.getInt(KEY_Q_OVERLAP, MixMath.DEFAULT_OVERLAP)),
            autoGainDb = MixMath.clampAutoGainDb(prefs.getInt(KEY_AUTO_GAIN_DB, MixMath.DEFAULT_AUTO_GAIN_DB)),
            smartCue = prefs.getBoolean(KEY_SMART_CUE, false),
            gateCue = prefs.getBoolean(KEY_GATE_CUE, false),
            quantize = prefs.getBoolean(KEY_QUANTIZE, true),
            quantizeStep = QuantizeStep.fromStored(prefs.getString(KEY_QUANTIZE_STEP, QuantizeStep.BEAT.name)),
            isolator = prefs.getBoolean(KEY_ISOLATOR, false),
            masterControlsSystemVolume = prefs.getBoolean(KEY_MASTER_SYSTEM_VOLUME, false),
            mixer = mixer,
            deckColorA = prefs.getInt(KEY_COLOR_A, DeckPalette.DEFAULT_A),
            deckColorB = prefs.getInt(KEY_COLOR_B, DeckPalette.DEFAULT_B),
            ejectLock = prefs.getBoolean(KEY_EJECT_LOCK, true),
            keyNotation = KeyNotation.fromStored(prefs.getString(KEY_NOTATION, KeyNotation.CAMELOT.name)),
            crossfaderCurve = CrossfaderCurve.fromStored(
                prefs.getString(KEY_CROSS_CURVE, CrossfaderCurve.SLOW_FADE.name),
            ),
        )
    }

    private fun applyLanguage(tag: String) {
        val locales = if (tag == "system") {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(tag)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    companion object {
        private const val KEY_LANG = "language"
        private const val KEY_DARK = "dark_theme"
        private const val KEY_AWAKE = "keep_awake"
        private const val KEY_BACKGROUND = "run_in_background"
        private const val KEY_OUTPUT = "output_kind"
        private const val KEY_OUTPUT_ID = "output_id"
        private const val KEY_AUTO_SYNC = "auto_sync"
        private const val KEY_PL_MIX = "playlist_auto_mix"
        private const val KEY_Q_MIX = "queue_auto_mix"
        private const val KEY_PL_LOOP = "playlist_loop"
        private const val KEY_PL_OVERLAP = "playlist_overlap"
        private const val KEY_Q_OVERLAP = "queue_overlap"
        private const val KEY_AUTO_GAIN_DB = "auto_gain_db"
        private const val KEY_SMART_CUE = "smart_cue"
        private const val KEY_GATE_CUE = "gate_cue"
        private const val KEY_QUANTIZE = "quantize"
        private const val KEY_QUANTIZE_STEP = "quantize_step"
        private const val KEY_ISOLATOR = "isolator"
        private const val KEY_MASTER_SYSTEM_VOLUME = "master_controls_system_volume"
        private const val KEY_COLOR_A = "deck_color_a"
        private const val KEY_COLOR_B = "deck_color_b"
        private const val KEY_EJECT_LOCK = "eject_lock"
        private const val KEY_NOTATION = "key_notation"
        private const val KEY_CROSS_CURVE = "crossfader_curve"
        private const val KEY_GAIN_AUTO_A = "gain_auto_a"
        private const val KEY_GAIN_AUTO_B = "gain_auto_b"
        private const val KEY_GAIN_A = "gain_a"
        private const val KEY_GAIN_B = "gain_b"
        private const val KEY_HI_A = "hi_a"
        private const val KEY_MID_A = "mid_a"
        private const val KEY_LOW_A = "low_a"
        private const val KEY_HI_B = "hi_b"
        private const val KEY_MID_B = "mid_b"
        private const val KEY_LOW_B = "low_b"
        private const val KEY_CH_A = "ch_a"
        private const val KEY_CH_B = "ch_b"
        private const val KEY_CROSS = "cross"
        private const val KEY_MASTER = "master"
    }
}

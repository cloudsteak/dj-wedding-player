package app.weddingcue.engine

/**
 * JNI wrapper around the WeddingCue native DJ engine.
 * The native handle stays valid until [close].
 */
class DjEngine : AutoCloseable {
    private val nativeHandle = NativeHandleGuard(nativeCreate())

    val handle: Long
        get() = nativeHandle.handle

    val created: Boolean get() = handle != 0L

    fun start(): Boolean = nativeHandle.read(false) { nativeStart(it) == 1 }

    fun stop() {
        nativeHandle.read { nativeStop(it) }
    }

    fun load(deck: Int, path: String): Boolean =
        nativeHandle.read(false) { nativeLoad(it, deck, path) == 1 }

    fun loadWithAnalysis(deck: Int, path: String, bpm: Float, key: Int, beatOffset: Float): Boolean =
        nativeHandle.read(false) { nativeLoadWithAnalysis(it, deck, path, bpm, key, beatOffset) == 1 }

    fun analyzeFile(path: String, bpm: FloatArray, key: IntArray, beatOffset: FloatArray): Boolean =
        nativeAnalyzeFile(path, bpm, key, beatOffset) == 1

    /** Empty string when the native load decoder can play the whole file. */
    fun checkPlayable(path: String): String = nativeCheckPlayable(path)

    fun aiffOpen(path: String): Long = nativeAiffOpen(path)

    /** [ok, sampleRate, channels, framesPresent, framesDeclared] */
    fun aiffInfo(handle: Long): LongArray = nativeAiffInfo(handle)

    fun aiffRead(handle: Long, out: FloatArray, frames: Int): Int = nativeAiffRead(handle, out, frames)

    fun aiffClose(handle: Long) = nativeAiffClose(handle)

    fun unload(deck: Int) = nativeHandle.read { nativeUnload(it, deck) }

    fun play(deck: Int, playing: Boolean) =
        nativeHandle.read { nativePlay(it, deck, if (playing) 1 else 0) }

    fun seek(deck: Int, seconds: Double) = nativeHandle.read { nativeSeek(it, deck, seconds) }

    fun setCue(deck: Int) = nativeHandle.read { nativeSetCue(it, deck) }

    fun jumpCue(deck: Int) = nativeHandle.read { nativeJumpCue(it, deck) }

    fun setHotcue(deck: Int, index: Int, seconds: Double) =
        nativeHandle.read { nativeSetHotcue(it, deck, index, seconds) }

    fun jumpHotcue(deck: Int, index: Int) = nativeHandle.read { nativeJumpHotcue(it, deck, index) }

    fun getHotcue(deck: Int, index: Int): Double =
        nativeHandle.read(-1.0) { nativeGetHotcue(it, deck, index) }

    fun clearHotcue(deck: Int, index: Int) = nativeHandle.read { nativeClearHotcue(it, deck, index) }

    fun setLoop(deck: Int, enabled: Boolean, bars: Float) =
        nativeHandle.read { nativeSetLoop(it, deck, if (enabled) 1 else 0, bars) }

    fun loopStart(deck: Int): Double = nativeHandle.read(0.0) { nativeLoopStart(it, deck) }

    fun loopEnd(deck: Int): Double = nativeHandle.read(0.0) { nativeLoopEnd(it, deck) }

    fun setRate(deck: Int, rate: Float) = nativeHandle.read { nativeSetRate(it, deck, rate) }

    fun setKeylock(deck: Int, enabled: Boolean) =
        nativeHandle.read { nativeSetKeylock(it, deck, if (enabled) 1 else 0) }

    fun setEq(deck: Int, lowDb: Float, midDb: Float, highDb: Float) =
        nativeHandle.read { nativeSetEq(it, deck, lowDb, midDb, highDb) }

    fun setFilter(deck: Int, amount: Float) = nativeHandle.read { nativeSetFilter(it, deck, amount) }

    fun setGain(deck: Int, linear: Float) = nativeHandle.read { nativeSetGain(it, deck, linear) }

    fun setFader(deck: Int, linear: Float) = nativeHandle.read { nativeSetFader(it, deck, linear) }

    fun setOutputDevice(deviceId: Int): Boolean =
        nativeHandle.read(false) { nativeSetOutputDevice(it, deviceId) == 1 }

    fun setXfader(x: Float) = nativeHandle.read { nativeSetXfader(it, x) }

    fun setMaster(linear: Float) = nativeHandle.read { nativeSetMaster(it, linear) }

    fun getBpm(deck: Int): Float = nativeHandle.read(0f) { nativeGetBpm(it, deck) }

    fun getKey(deck: Int): Int = nativeHandle.read(-1) { nativeGetKey(it, deck) }

    fun getBeatOffset(deck: Int): Float = nativeHandle.read(0f) { nativeGetBeatOffset(it, deck) }

    fun nudgeGrid(deck: Int, seconds: Float) = nativeHandle.read { nativeNudgeGrid(it, deck, seconds) }

    fun beatJump(deck: Int, beats: Int) = nativeHandle.read { nativeBeatJump(it, deck, beats) }

    fun waveformBins(): Int = nativeWaveformBins()

    fun waveformCopy(deck: Int, minOut: FloatArray, maxOut: FloatArray): Int {
        val bins = minOf(minOut.size, maxOut.size, waveformBins())
        return nativeHandle.read(0) { nativeWaveformCopy(it, deck, minOut, maxOut, bins) }
    }

    fun position(deck: Int): Double = nativeHandle.read(0.0) { nativePosition(it, deck) }

    fun duration(deck: Int): Double = nativeHandle.read(0.0) { nativeDuration(it, deck) }

    fun playing(deck: Int): Boolean = nativeHandle.read(false) { nativePlaying(it, deck) == 1 }

    fun loaded(deck: Int): Boolean = nativeHandle.read(false) { nativeLoaded(it, deck) == 1 }

    fun lastError(): String = nativeLastError()

    fun sourceLost(deck: Int): Boolean = nativeHandle.read(false) { nativeSourceLost(it, deck) == 1 }

    fun sourceLostReason(deck: Int): Int = nativeHandle.read(0) { nativeSourceLostReason(it, deck) }

    fun debugInjectReadFailure(deck: Int, seconds: Double) =
        nativeHandle.read { nativeDebugInjectReadFailure(it, deck, seconds) }

    fun getLevel(deck: Int, loudnessDb: FloatArray, peakDb: FloatArray) =
        nativeHandle.read { nativeGetLevel(it, deck, loudnessDb, peakDb) }

    fun getMeter(deck: Int): Float = nativeHandle.read(0f) { nativeGetMeter(it, deck) }

    fun gapReset() = nativeHandle.read { nativeGapReset(it) }

    fun gapGet(): IntArray = nativeHandle.read(IntArray(3)) { nativeGapGet(it) }

    fun rtAllocReset() = nativeHandle.read { nativeRtAllocReset() }

    fun rtAllocCount(): Long = nativeHandle.read(0L) { nativeRtAllocCount() }

    fun streamInfo(): StreamInfo {
        val raw = nativeHandle.read(IntArray(7) { if (it == 6) -1 else 0 }) { nativeStreamInfo(it) }
        return StreamInfo(
            available = raw.getOrElse(0) { 0 } == 1,
            sampleRate = raw.getOrElse(1) { 0 },
            framesPerBurst = raw.getOrElse(2) { 0 },
            performanceMode = raw.getOrElse(3) { 0 },
            sharingMode = raw.getOrElse(4) { 0 },
            mmap = raw.getOrElse(5) { 0 } == 1,
            xrunCount = raw.getOrElse(6) { -1 },
        )
    }

    override fun close() {
        nativeHandle.close { current ->
            nativeStop(current)
            nativeDestroy(current)
        }
    }

    data class StreamInfo(
        val available: Boolean,
        val sampleRate: Int,
        val framesPerBurst: Int,
        val performanceMode: Int,
        val sharingMode: Int,
        val mmap: Boolean,
        val xrunCount: Int,
    ) {
        fun performanceLabel(): String = when (performanceMode) {
            10 -> "None"
            11 -> "PowerSaving"
            12 -> "LowLatency"
            else -> performanceMode.toString()
        }

        fun sharingLabel(): String = when (sharingMode) {
            0 -> "Exclusive"
            1 -> "Shared"
            else -> sharingMode.toString()
        }
    }

    companion object {
        init {
            System.loadLibrary("dj_engine")
        }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeStart(handle: Long): Int
    private external fun nativeStop(handle: Long)
    private external fun nativeLoad(handle: Long, deck: Int, path: String): Int
    private external fun nativeLoadWithAnalysis(
        handle: Long,
        deck: Int,
        path: String,
        bpm: Float,
        key: Int,
        beatOffset: Float,
    ): Int
    private external fun nativeCheckPlayable(path: String): String
    private external fun nativeAiffOpen(path: String): Long
    private external fun nativeAiffInfo(handle: Long): LongArray
    private external fun nativeAiffRead(handle: Long, out: FloatArray, frames: Int): Int
    private external fun nativeAiffClose(handle: Long)
    private external fun nativeAnalyzeFile(
        path: String,
        bpm: FloatArray,
        key: IntArray,
        beatOffset: FloatArray,
    ): Int
    private external fun nativeUnload(handle: Long, deck: Int)
    private external fun nativePlay(handle: Long, deck: Int, playing: Int)
    private external fun nativeSeek(handle: Long, deck: Int, seconds: Double)
    private external fun nativeSetCue(handle: Long, deck: Int)
    private external fun nativeJumpCue(handle: Long, deck: Int)
    private external fun nativeSetHotcue(handle: Long, deck: Int, index: Int, seconds: Double)
    private external fun nativeJumpHotcue(handle: Long, deck: Int, index: Int)
    private external fun nativeGetHotcue(handle: Long, deck: Int, index: Int): Double
    private external fun nativeClearHotcue(handle: Long, deck: Int, index: Int)
    private external fun nativeSetLoop(handle: Long, deck: Int, enabled: Int, bars: Float)
    private external fun nativeLoopStart(handle: Long, deck: Int): Double
    private external fun nativeLoopEnd(handle: Long, deck: Int): Double
    private external fun nativeSetRate(handle: Long, deck: Int, rate: Float)
    private external fun nativeSetKeylock(handle: Long, deck: Int, enabled: Int)
    private external fun nativeSetEq(handle: Long, deck: Int, lowDb: Float, midDb: Float, highDb: Float)
    private external fun nativeSetFilter(handle: Long, deck: Int, amount: Float)
    private external fun nativeSetGain(handle: Long, deck: Int, linear: Float)
    private external fun nativeSetFader(handle: Long, deck: Int, linear: Float)
    private external fun nativeSetOutputDevice(handle: Long, deviceId: Int): Int
    private external fun nativeSetXfader(handle: Long, x: Float)
    private external fun nativeSetMaster(handle: Long, linear: Float)
    private external fun nativeGetBpm(handle: Long, deck: Int): Float
    private external fun nativeGetKey(handle: Long, deck: Int): Int
    private external fun nativeGetBeatOffset(handle: Long, deck: Int): Float
    private external fun nativeNudgeGrid(handle: Long, deck: Int, seconds: Float)
    private external fun nativeBeatJump(handle: Long, deck: Int, beats: Int)
    private external fun nativeWaveformBins(): Int
    private external fun nativeWaveformCopy(
        handle: Long,
        deck: Int,
        minOut: FloatArray,
        maxOut: FloatArray,
        bins: Int,
    ): Int
    private external fun nativePosition(handle: Long, deck: Int): Double
    private external fun nativeDuration(handle: Long, deck: Int): Double
    private external fun nativePlaying(handle: Long, deck: Int): Int
    private external fun nativeLoaded(handle: Long, deck: Int): Int
    private external fun nativeLastError(): String
    private external fun nativeSourceLost(handle: Long, deck: Int): Int
    private external fun nativeSourceLostReason(handle: Long, deck: Int): Int
    private external fun nativeDebugInjectReadFailure(handle: Long, deck: Int, seconds: Double)
    private external fun nativeGetLevel(handle: Long, deck: Int, loudnessDb: FloatArray, peakDb: FloatArray)
    private external fun nativeGetMeter(handle: Long, deck: Int): Float
    private external fun nativeStreamInfo(handle: Long): IntArray
    private external fun nativeGapReset(handle: Long)
    private external fun nativeGapGet(handle: Long): IntArray
    private external fun nativeRtAllocReset()
    private external fun nativeRtAllocCount(): Long
}

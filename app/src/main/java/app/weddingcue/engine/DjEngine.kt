package app.weddingcue.engine

/**
 * JNI wrapper around the SideDeck native DJ engine.
 * The native handle stays valid until [close].
 */
class DjEngine : AutoCloseable {
    @Volatile
    var handle: Long = nativeCreate()
        private set

    val created: Boolean get() = handle != 0L

    fun start(): Boolean = nativeStart(handle) == 1

    fun stop() {
        if (handle != 0L) nativeStop(handle)
    }

    fun load(deck: Int, path: String): Boolean = nativeLoad(handle, deck, path) == 1

    fun loadWithAnalysis(deck: Int, path: String, bpm: Float, key: Int, beatOffset: Float): Boolean =
        nativeLoadWithAnalysis(handle, deck, path, bpm, key, beatOffset) == 1

    fun analyzeFile(path: String, bpm: FloatArray, key: IntArray, beatOffset: FloatArray): Boolean =
        nativeAnalyzeFile(path, bpm, key, beatOffset) == 1

    fun unload(deck: Int) = nativeUnload(handle, deck)

    fun play(deck: Int, playing: Boolean) = nativePlay(handle, deck, if (playing) 1 else 0)

    fun seek(deck: Int, seconds: Double) = nativeSeek(handle, deck, seconds)

    fun setCue(deck: Int) = nativeSetCue(handle, deck)

    fun jumpCue(deck: Int) = nativeJumpCue(handle, deck)

    fun setHotcue(deck: Int, index: Int, seconds: Double) = nativeSetHotcue(handle, deck, index, seconds)

    fun jumpHotcue(deck: Int, index: Int) = nativeJumpHotcue(handle, deck, index)

    fun getHotcue(deck: Int, index: Int): Double = nativeGetHotcue(handle, deck, index)

    fun clearHotcue(deck: Int, index: Int) = nativeClearHotcue(handle, deck, index)

    fun setLoop(deck: Int, enabled: Boolean, bars: Float) =
        nativeSetLoop(handle, deck, if (enabled) 1 else 0, bars)

    fun loopStart(deck: Int): Double = nativeLoopStart(handle, deck)

    fun loopEnd(deck: Int): Double = nativeLoopEnd(handle, deck)

    fun setRate(deck: Int, rate: Float) = nativeSetRate(handle, deck, rate)

    fun setKeylock(deck: Int, enabled: Boolean) = nativeSetKeylock(handle, deck, if (enabled) 1 else 0)

    fun setEq(deck: Int, lowDb: Float, midDb: Float, highDb: Float) =
        nativeSetEq(handle, deck, lowDb, midDb, highDb)

    fun setFilter(deck: Int, amount: Float) = nativeSetFilter(handle, deck, amount)

    fun setGain(deck: Int, linear: Float) = nativeSetGain(handle, deck, linear)

    fun setFader(deck: Int, linear: Float) = nativeSetFader(handle, deck, linear)

    fun setOutputDevice(deviceId: Int): Boolean = nativeSetOutputDevice(handle, deviceId) == 1

    fun setXfader(x: Float) = nativeSetXfader(handle, x)

    fun setMaster(linear: Float) = nativeSetMaster(handle, linear)

    fun getBpm(deck: Int): Float = nativeGetBpm(handle, deck)

    fun getKey(deck: Int): Int = nativeGetKey(handle, deck)

    fun getBeatOffset(deck: Int): Float = nativeGetBeatOffset(handle, deck)

    fun nudgeGrid(deck: Int, seconds: Float) = nativeNudgeGrid(handle, deck, seconds)

    fun beatJump(deck: Int, beats: Int) = nativeBeatJump(handle, deck, beats)

    fun waveformBins(): Int = nativeWaveformBins()

    fun waveformCopy(deck: Int, minOut: FloatArray, maxOut: FloatArray): Int {
        val bins = minOf(minOut.size, maxOut.size, waveformBins())
        return nativeWaveformCopy(handle, deck, minOut, maxOut, bins)
    }

    fun position(deck: Int): Double = nativePosition(handle, deck)

    fun duration(deck: Int): Double = nativeDuration(handle, deck)

    fun playing(deck: Int): Boolean = nativePlaying(handle, deck) == 1

    fun loaded(deck: Int): Boolean = nativeLoaded(handle, deck) == 1

    fun lastError(): String = nativeLastError()

    fun getLevel(deck: Int, loudnessDb: FloatArray, peakDb: FloatArray) =
        nativeGetLevel(handle, deck, loudnessDb, peakDb)

    fun getMeter(deck: Int): Float = nativeGetMeter(handle, deck)

    fun streamInfo(): StreamInfo {
        val raw = nativeStreamInfo(handle)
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
        val current = handle
        handle = 0L
        if (current != 0L) {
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
    private external fun nativeGetLevel(handle: Long, deck: Int, loudnessDb: FloatArray, peakDb: FloatArray)
    private external fun nativeGetMeter(handle: Long, deck: Int): Float
    private external fun nativeStreamInfo(handle: Long): IntArray
}

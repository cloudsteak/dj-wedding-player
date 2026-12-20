package app.weddingcue.engine

import android.content.Context
import android.media.AudioDeviceInfo
import android.net.Uri
import android.util.Log
import java.util.concurrent.Executors

/**
 * One SideDeck engine for both decks. The Oboe stream stays open for the life
 * of the host, including while a deck is empty.
 */
internal class NativeEngineHost(context: Context) {
    val engine = DjEngine()
    private val access = EngineTrackAccess(context.applicationContext)
    private val audio = Executors.newSingleThreadExecutor()

    init {
        check(engine.created) { "dj_create failed" }
        audio.execute {
            if (!engine.start()) {
                Log.e(TAG, engine.lastError().ifBlank { "dj_start failed" })
                return@execute
            }
            engine.setXfader(0.5f)
            engine.setMaster(1f)
            engine.setFader(0, 1f)
            engine.setFader(1, 1f)
            engine.setKeylock(0, true)
            engine.setKeylock(1, true)
        }
    }

    fun load(deck: Int, uri: Uri): EngineTrackAccess.OpenedTrack {
        var track = access.open(uri)
        if (engine.load(deck, track.path)) return track
        if (track.usedFdPath) {
            Log.w(TAG, "fd path failed for deck $deck: ${engine.lastError()}; copying to cache")
            track.close()
            track = access.copyToCache(uri)
            if (engine.load(deck, track.path)) return track
        }
        val err = engine.lastError().ifBlank { "dj_load failed" }
        track.close()
        error(err)
    }

    fun setOutputDevice(device: AudioDeviceInfo?) {
        val id = device?.id ?: 0
        audio.execute {
            if (!engine.setOutputDevice(id) && id != 0) {
                engine.setOutputDevice(0)
            }
        }
    }

    fun stopStream() {
        audio.execute { engine.stop() }
    }

    fun startStream() {
        audio.execute { engine.start() }
    }

    companion object {
        private const val TAG = "WeddingCueEngine"
    }
}

package app.weddingcue.data

import android.content.Context
import app.weddingcue.engine.WaveformAnalysis
import app.weddingcue.model.Waveform
import java.io.File
import java.security.MessageDigest

object WaveformStore {
    fun file(context: Context, trackId: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(trackId.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }.take(32)
        val dir = File(context.filesDir, "analysis").apply { mkdirs() }
        return File(dir, "$name.wf")
    }

    fun save(context: Context, trackId: String, bytes: ByteArray) {
        file(context, trackId).writeBytes(bytes)
    }

    /** Old headerless files return null so the track is measured again. */
    fun load(context: Context, trackId: String): Waveform? {
        val file = file(context, trackId)
        if (!file.exists() || file.length() < 20) return null
        val data = WaveformAnalysis.decode(file.readBytes()) ?: return null
        return Waveform(data)
    }
}

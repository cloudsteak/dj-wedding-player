package app.weddingcue.data

import android.content.Context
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

    fun save(context: Context, trackId: String, peaks: ByteArray) {
        file(context, trackId).writeBytes(peaks)
    }

    fun load(context: Context, trackId: String): Waveform? {
        val file = file(context, trackId)
        if (!file.exists() || file.length() < 8) return null
        return Waveform(file.readBytes())
    }
}

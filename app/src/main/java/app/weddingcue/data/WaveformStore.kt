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

    fun save(context: Context, trackId: String, bands: ByteArray) {
        file(context, trackId).writeBytes(bands)
    }

    fun load(context: Context, trackId: String): Waveform? {
        val file = file(context, trackId)
        if (!file.exists() || file.length() < 8) return null
        val bytes = file.readBytes()
        if (bytes.size >= 24 && bytes.size % 3 == 0) {
            val count = bytes.size / 3
            val peaks = ByteArray(count) { index ->
                val red = bytes[index * 3].toInt() and 0xFF
                val green = bytes[index * 3 + 1].toInt() and 0xFF
                val blue = bytes[index * 3 + 2].toInt() and 0xFF
                maxOf(red, green, blue).toByte()
            }
            return Waveform(peaks, bytes)
        }
        return Waveform(bytes)
    }
}

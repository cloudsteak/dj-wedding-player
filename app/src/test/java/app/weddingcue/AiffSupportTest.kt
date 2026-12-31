package app.weddingcue

import app.weddingcue.data.AiffTags
import app.weddingcue.data.AudioFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class AiffSupportTest {
    @Test
    fun recognizesAiffNamesAndMimeTypes() {
        assertTrue(AudioFormats.isRecognized("song.aif", null))
        assertTrue(AudioFormats.isRecognized("song.AIFF", null))
        assertTrue(AudioFormats.isRecognized("song.aifc", null))
        assertTrue(AudioFormats.isRecognized("song", "audio/aiff"))
        assertTrue(AudioFormats.isRecognized("song", "audio/x-aiff"))
        assertTrue(AudioFormats.isRecognized("song", "audio/x-aifc"))
        assertTrue(AudioFormats.isRecognized("song.wav", null))
        assertTrue(AudioFormats.isRecognized("song.mp3", null))
        assertFalse(AudioFormats.isRecognized("song.flac", "audio/flac"))
        assertEquals("aiff", AudioFormats.cacheExtension("track.aiff"))
        assertEquals("aif", AudioFormats.cacheExtension("track.aif"))
        assertEquals("aifc", AudioFormats.cacheExtension("track", "audio/x-aifc"))
        assertEquals("wav", AudioFormats.cacheExtension("track.wav"))
        assertEquals("mp3", AudioFormats.cacheExtension("track.bin"))
    }

    @Test
    fun readsNameAuthAndKeepsMissingTagsEmpty() {
        val tagged = aiff(name = "Waltz", auth = "Band")
        val tags = AiffTags.read(ByteArrayInputStream(tagged))
        assertEquals("Waltz", tags?.title)
        assertEquals("Band", tags?.artist)
        assertEquals(1000L, tags?.durationMs)

        val bare = AiffTags.read(ByteArrayInputStream(aiff(name = null, auth = null)))
        assertNull(bare?.title)
        assertNull(bare?.artist)
        assertEquals(1000L, bare?.durationMs)
    }

    private fun aiff(name: String?, auth: String?): ByteArray {
        val body = ByteArrayOutputStream()
        fun chunk(id: String, data: ByteArray) {
            body.write(id.toByteArray(Charsets.US_ASCII))
            body.write(be32(data.size))
            body.write(data)
            if (data.size and 1 == 1) body.write(0)
        }
        val comm = ByteArrayOutputStream()
        comm.write(be16(1))
        comm.write(be32(44100))
        comm.write(be16(16))
        comm.write(rate44100())
        chunk("COMM", comm.toByteArray())
        if (name != null) chunk("NAME", name.toByteArray(Charsets.US_ASCII))
        if (auth != null) chunk("AUTH", auth.toByteArray(Charsets.US_ASCII))
        val ssnd = ByteArrayOutputStream()
        ssnd.write(be32(0))
        ssnd.write(be32(0))
        ssnd.write(ByteArray(44100 * 2))
        chunk("SSND", ssnd.toByteArray())
        val payload = body.toByteArray()
        val file = ByteArrayOutputStream()
        file.write("FORM".toByteArray(Charsets.US_ASCII))
        file.write(be32(4 + payload.size))
        file.write("AIFF".toByteArray(Charsets.US_ASCII))
        file.write(payload)
        return file.toByteArray()
    }

    private fun be16(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())

    private fun be32(value: Int) = byteArrayOf(
        (value shr 24).toByte(),
        (value shr 16).toByte(),
        (value shr 8).toByte(),
        value.toByte(),
    )

    private fun rate44100(): ByteArray {
        // 44100 Hz as 80-bit IEEE extended.
        return byteArrayOf(
            0x40, 0x0E, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0,
        )
    }
}

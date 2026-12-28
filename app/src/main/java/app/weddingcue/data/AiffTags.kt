package app.weddingcue.data

import java.io.InputStream
import java.nio.charset.Charset

/**
 * Title and artist from an AIFF file. Missing tags are not an error.
 * NAME is the title, AUTH is the artist. An embedded ID3 chunk can supply
 * TIT2 and TPE1 when those text chunks are absent.
 */
object AiffTags {
    data class Tags(
        val title: String?,
        val artist: String?,
        val durationMs: Long,
    )

    fun read(input: InputStream): Tags? {
        val head = readExact(input, 12) ?: return null
        if (!head.copyOfRange(0, 4).contentEquals("FORM".toByteArray()) ) return null
        val form = String(head, 8, 4, Charsets.US_ASCII)
        if (form != "AIFF" && form != "AIFC") return null
        var name: String? = null
        var auth: String? = null
        var id3Title: String? = null
        var id3Artist: String? = null
        var durationMs = 0L
        var guard = 0
        while (guard++ < 4096) {
            val hdr = readExact(input, 8) ?: break
            val id = String(hdr, 0, 4, Charsets.US_ASCII)
            val size = be32(hdr, 4)
            if (size < 0 || size > 8_000_000) break
            val data = readExact(input, size) ?: break
            if (size and 1 == 1) {
                if (input.read() < 0) break
            }
            when (id) {
                "NAME" -> name = textChunk(data)
                "AUTH" -> auth = textChunk(data)
                "COMM" -> durationMs = commDurationMs(data, form == "AIFC")
                "ID3 " -> {
                    val id3 = id3Text(data)
                    id3Title = id3.first
                    id3Artist = id3.second
                }
            }
        }
        return Tags(
            title = name ?: id3Title,
            artist = auth ?: id3Artist,
            durationMs = durationMs,
        )
    }

    private fun commDurationMs(data: ByteArray, aifc: Boolean): Long {
        if (data.size < 18) return 0L
        if (aifc && data.size < 22) return 0L
        val frames = be32(data, 2).toLong() and 0xffffffffL
        val rate = extendedRate(data, 8) ?: return 0L
        if (frames <= 0L || rate <= 0) return 0L
        return frames * 1000L / rate
    }

    private fun extendedRate(b: ByteArray, offset: Int): Int? {
        if (offset + 10 > b.size) return null
        val expon = ((b[offset].toInt() and 0xff) shl 8) or (b[offset + 1].toInt() and 0xff)
        if (expon and 0x8000 != 0) return null
        val exp = expon and 0x7fff
        if (exp == 0x7fff) return null
        var mant = 0uL
        for (i in 0 until 8) {
            mant = (mant shl 8) or (b[offset + 2 + i].toUByte().toULong())
        }
        if (exp == 0 && mant == 0uL) return null
        // The 64-bit mantissa often has the high bit set, so it must stay unsigned.
        val value = Math.scalb(mant.toDouble(), exp - 16383 - 63)
        if (!value.isFinite() || value < 1.0 || value > 768000.0) return null
        return Math.round(value).toInt()
    }

    private fun textChunk(data: ByteArray): String? {
        val text = decodeText(data).trim { it <= ' ' || it == '\u0000' }
        return text.takeIf { it.isNotEmpty() }
    }

    private fun decodeText(data: ByteArray): String {
        val utf8 = runCatching { String(data, Charsets.UTF_8) }.getOrNull()
        if (utf8 != null && !utf8.contains('\uFFFD')) return utf8
        return String(data, Charset.forName("ISO-8859-1"))
    }

    private fun id3Text(data: ByteArray): Pair<String?, String?> {
        if (data.size < 10 || data[0] != 'I'.code.toByte() || data[1] != 'D'.code.toByte() || data[2] != '3'.code.toByte()) {
            return null to null
        }
        val major = data[3].toInt() and 0xff
        if (major != 3 && major != 4) return null to null
        val flags = data[5].toInt() and 0xff
        if (flags and 0x80 != 0) return null to null
        val tagSize = syncsafe(data, 6)
        var pos = 10
        val end = minOf(data.size, 10 + tagSize)
        var title: String? = null
        var artist: String? = null
        while (pos + 10 <= end) {
            val id = String(data, pos, 4, Charsets.US_ASCII)
            if (id[0] == '\u0000') break
            val frameSize = if (major == 4) syncsafe(data, pos + 4) else be32(data, pos + 4)
            pos += 10
            if (frameSize <= 0 || pos + frameSize > end) break
            if (id == "TIT2" || id == "TPE1") {
                val text = id3String(data, pos, frameSize)
                if (id == "TIT2" && title == null) title = text
                if (id == "TPE1" && artist == null) artist = text
            }
            pos += frameSize
        }
        return title to artist
    }

    private fun id3String(data: ByteArray, offset: Int, size: Int): String? {
        if (size < 2) return null
        val encoding = data[offset].toInt() and 0xff
        val payload = data.copyOfRange(offset + 1, offset + size)
        val text = when (encoding) {
            0 -> String(payload, Charset.forName("ISO-8859-1"))
            1 -> String(payload, Charset.forName("UTF-16"))
            2 -> String(payload, Charset.forName("UTF-16BE"))
            3 -> String(payload, Charsets.UTF_8)
            else -> return null
        }.trim { it <= ' ' || it == '\u0000' }
        return text.takeIf { it.isNotEmpty() }
    }

    private fun syncsafe(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0x7f) shl 21) or
            ((data[offset + 1].toInt() and 0x7f) shl 14) or
            ((data[offset + 2].toInt() and 0x7f) shl 7) or
            (data[offset + 3].toInt() and 0x7f)
    }

    private fun be32(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xff) shl 24) or
            ((data[offset + 1].toInt() and 0xff) shl 16) or
            ((data[offset + 2].toInt() and 0xff) shl 8) or
            (data[offset + 3].toInt() and 0xff)
    }

    private fun readExact(input: InputStream, size: Int): ByteArray? {
        val out = ByteArray(size)
        var got = 0
        while (got < size) {
            val n = input.read(out, got, size - got)
            if (n < 0) return null
            got += n
        }
        return out
    }
}

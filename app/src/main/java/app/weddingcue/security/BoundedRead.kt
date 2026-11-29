package app.weddingcue.security

import java.io.ByteArrayOutputStream
import java.io.InputStream

object BoundedRead {
    const val MAX_TEXT_BYTES = 4 * 1024 * 1024

    fun text(input: InputStream, maxBytes: Int = MAX_TEXT_BYTES): String {
        val buffer = ByteArray(8 * 1024)
        val output = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) error("too-large")
            output.write(buffer, 0, read)
        }
        return output.toString(Charsets.UTF_8.name())
    }
}

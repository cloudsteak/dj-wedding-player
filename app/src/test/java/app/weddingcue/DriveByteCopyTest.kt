package app.weddingcue

import app.weddingcue.drive.DriveByteCopy
import app.weddingcue.drive.ProgressGate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

class DriveByteCopyTest {
    @Test
    fun copiedBytesMatchTheSourceChecksum() {
        val source = ByteArray(BUFFER * 3 + 1000) { index -> (index * 17 + 3).toByte() }
        val dir = File("build/drive-copy-test").apply { mkdirs() }
        val file = File(dir, "full.bin")
        file.delete()
        val copied = DriveByteCopy.copyToFile(
            input = ByteArrayInputStream(source),
            file = file,
            append = false,
            already = 0L,
            expectedTotal = source.size.toLong(),
            maxBytes = source.size.toLong() + 1024,
            stopReason = { null },
        )
        assertEquals(source.size.toLong(), copied)
        assertEquals(source.size.toLong(), file.length())
        assertArrayEquals(sha256(source), sha256(file.readBytes()))
        file.delete()
    }

    @Test
    fun interruptedStreamDeletesThePartialAndDoesNotSucceed() {
        val dir = File("build/drive-copy-test").apply { mkdirs() }
        val file = File(dir, "partial.bin")
        file.delete()
        val broken = object : InputStream() {
            private var left = BUFFER + 50
            override fun read(): Int = if (left-- > 0) 7 else throw IOException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) throw IOException("reset")
                val n = minOf(len, left)
                left -= n
                return n
            }
        }
        val error = runCatching {
            DriveByteCopy.copyToFile(
                input = broken,
                file = file,
                append = false,
                already = 0L,
                expectedTotal = BUFFER * 4L,
                maxBytes = BUFFER * 8L,
                stopReason = { null },
            )
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertFalse(file.exists())
    }

    @Test
    fun shortStreamDeletesThePartial() {
        val dir = File("build/drive-copy-test").apply { mkdirs() }
        val file = File(dir, "short.bin")
        file.delete()
        val error = runCatching {
            DriveByteCopy.copyToFile(
                input = ByteArrayInputStream(ByteArray(1000)),
                file = file,
                append = false,
                already = 0L,
                expectedTotal = 5000L,
                maxBytes = 5000L + 1024,
                stopReason = { null },
            )
        }.exceptionOrNull()
        assertTrue(error is DriveByteCopy.Stopped)
        assertEquals("short", (error as DriveByteCopy.Stopped).reason)
        assertFalse(file.exists())
    }

    @Test
    fun cancelDeletesThePartial() {
        val dir = File("build/drive-copy-test").apply { mkdirs() }
        val file = File(dir, "cancel.bin")
        file.delete()
        var reads = 0
        val error = runCatching {
            DriveByteCopy.copyToFile(
                input = ByteArrayInputStream(ByteArray(BUFFER * 4)),
                file = file,
                append = false,
                already = 0L,
                expectedTotal = BUFFER * 4L,
                maxBytes = BUFFER * 8L,
                stopReason = { if (reads++ > 0) "cancelled" else null },
            )
        }.exceptionOrNull()
        assertEquals("cancelled", (error as DriveByteCopy.Stopped).reason)
        assertFalse(file.exists())
    }

    @Test
    fun pauseKeepsThePartialForResume() {
        val dir = File("build/drive-copy-test").apply { mkdirs() }
        val file = File(dir, "pause.bin")
        file.delete()
        var reads = 0
        val error = runCatching {
            DriveByteCopy.copyToFile(
                input = ByteArrayInputStream(ByteArray(BUFFER * 4)),
                file = file,
                append = false,
                already = 0L,
                expectedTotal = BUFFER * 4L,
                maxBytes = BUFFER * 8L,
                stopReason = { if (reads++ > 0) "paused" else null },
                deleteOnStop = { it != "paused" },
            )
        }.exceptionOrNull()
        assertEquals("paused", (error as DriveByteCopy.Stopped).reason)
        assertTrue(file.exists())
        assertTrue(file.length() > 0L)
        file.delete()
    }

    @Test
    fun retryAfterFailureStartsFromAnEmptyFile() {
        val dir = File("build/drive-copy-test").apply { mkdirs() }
        val file = File(dir, "retry.bin")
        file.writeBytes(byteArrayOf(1, 2, 3))
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("drop")
        }
        assertTrue(runCatching {
            DriveByteCopy.copyToFile(
                input = broken,
                file = file,
                append = true,
                already = 3L,
                expectedTotal = 100L,
                maxBytes = 200L,
                stopReason = { null },
            )
        }.isFailure)
        assertFalse(file.exists())
        val source = ByteArray(4000) { it.toByte() }
        val copied = DriveByteCopy.copyToFile(
            input = ByteArrayInputStream(source),
            file = file,
            append = false,
            already = 0L,
            expectedTotal = source.size.toLong(),
            maxBytes = source.size.toLong(),
            stopReason = { null },
        )
        assertEquals(source.size.toLong(), copied)
        assertArrayEquals(source, file.readBytes())
        file.delete()
    }

    @Test
    fun progressGateSkipsUpdatesInsideTheInterval() {
        val gate = ProgressGate(200L)
        assertTrue(gate.allow(0L))
        assertFalse(gate.allow(100L))
        assertTrue(gate.allow(200L))
        assertFalse(gate.allow(399L))
        assertTrue(gate.allow(150L, force = true))
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    companion object {
        private const val BUFFER = DriveByteCopy.BUFFER_BYTES
    }
}

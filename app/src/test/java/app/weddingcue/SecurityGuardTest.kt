package app.weddingcue

import app.weddingcue.security.DriveSecurity
import app.weddingcue.security.StorageGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SecurityGuardTest {
    @Test
    fun driveLinksStayOnGoogleHttps() {
        assertTrue(DriveSecurity.allowed("https://www.googleapis.com/drive/v3/files"))
        assertTrue(DriveSecurity.allowed("https://lh3.googleusercontent.com/download"))
        assertTrue(DriveSecurity.keepsAuthorization("https://www.googleapis.com/drive/v3/files?alt=media"))
        assertFalse(DriveSecurity.keepsAuthorization("https://lh3.googleusercontent.com/download"))
        assertFalse(DriveSecurity.allowed("http://www.googleapis.com/drive/v3/files"))
        assertFalse(DriveSecurity.allowed("https://evil.example/www.googleapis.com"))
        assertFalse(DriveSecurity.allowed("https://user:pass@www.googleapis.com/drive"))
        assertNull(DriveSecurity.fileId("../weddingcue"))
        assertNull(DriveSecurity.fileId("id' or name = 'x"))
        assertEquals("abc_DEF-1", DriveSecurity.fileId("abc_DEF-1"))
        assertEquals("abc_DEF-1", DriveSecurity.pageToken("abc_DEF-1"))
        assertEquals("tok+en/==", DriveSecurity.pageToken("tok+en/=="))
        assertEquals("~!!~token", DriveSecurity.pageToken("~!!~token"))
        assertEquals("a".repeat(600), DriveSecurity.pageToken("a".repeat(600)))
        assertNull(DriveSecurity.pageToken("tok en"))
        assertNull(DriveSecurity.pageToken("a".repeat(4097)))
    }

    @Test
    fun redirectDropsUnknownHosts() {
        val current = "https://www.googleapis.com/drive/v3/files/abc?alt=media"
        val next = DriveSecurity.resolveRedirect(current, "https://lh3.googleusercontent.com/u/0/file")
        assertEquals("https://lh3.googleusercontent.com/u/0/file", next)
        assertNull(DriveSecurity.resolveRedirect(current, "https://evil.example/steal"))
        assertNull(DriveSecurity.resolveRedirect(current, "http://lh3.googleusercontent.com/file"))
    }

    @Test
    fun cacheNamesCannotLeaveTheDirectory() {
        val root = File("build/security-guard").apply { mkdirs() }
        assertTrue(StorageGuard.childFile(root, "track.mp3")!!.parentFile == root.canonicalFile)
        assertNull(StorageGuard.childFile(root, "../weddingcue.db"))
        assertNull(StorageGuard.childFile(root, "nested/track.mp3"))
        val outside = File(root, "../outside.mp3")
        assertFalse(StorageGuard.isDirectChild(root, outside))
    }
}

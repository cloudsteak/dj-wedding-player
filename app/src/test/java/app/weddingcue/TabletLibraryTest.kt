package app.weddingcue

import app.weddingcue.data.TrackEntity
import app.weddingcue.data.preferredTabletCopy
import app.weddingcue.data.sameTabletFile
import app.weddingcue.data.uniqueTabletFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabletLibraryTest {
    @Test
    fun sameNameAndSizeIsTheSameFile() {
        assertTrue(sameTabletFile("Ava Max-Kings & Queens.wav", 28639104, "ava max-kings & queens.wav", 28639104))
        assertFalse(sameTabletFile("Ava Max-Kings & Queens.wav", 28639104, "Ava Max-Kings & Queens.wav", 12))
        assertFalse(sameTabletFile("one.wav", 10, "two.wav", 10))
    }

    @Test
    fun unknownSizeStillMatchesTheName() {
        assertTrue(sameTabletFile("song.wav", 0, "song.wav", 28639104))
    }

    @Test
    fun scanKeepsOneCopyOfTheSameFile() {
        val first = track("tablet:audio/1", "song.wav", 100)
        val second = track("tablet:downloads/9", "SONG.wav", 100)
        val other = track("tablet:audio/2", "other.wav", 100)
        val unique = uniqueTabletFiles(listOf(first, second, other))
        assertEquals(listOf(first.id, other.id), unique.map { it.id })
    }

    @Test
    fun analyzedCopyWinsOverAFreshDuplicate() {
        val fresh = track("tablet:downloads/9", "song.wav", 100)
        val ready = track("tablet:audio/1", "song.wav", 100).copy(bpm = 128f, analysisState = "ready", musicalKey = "Am")
        val kept = preferredTabletCopy(fresh, ready) { true }
        assertEquals(ready.id, kept.id)
    }

    private fun track(id: String, fileName: String, sizeBytes: Long) = TrackEntity(
        id = id,
        title = fileName,
        artist = "",
        fileName = fileName,
        durationMs = 0L,
        source = "tablet",
        playUri = "content://media/$id",
        folderUri = "tablet:library",
        driveFileId = null,
        downloaded = false,
        readable = true,
        sizeBytes = sizeBytes,
        bpm = null,
        firstBeatMs = null,
        rms = null,
        analysisState = "none",
    )
}

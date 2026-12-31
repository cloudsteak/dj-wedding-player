package app.weddingcue

import app.weddingcue.data.LoadGate
import app.weddingcue.data.TrackEntity
import app.weddingcue.data.TrackFileStatus
import app.weddingcue.data.TrackLoadGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackFileStatusTest {
    @Test
    fun pendingBecomesOkOrDamagedAfterAnalysis() {
        assertEquals(TrackFileStatus.OK, TrackFileStatus.afterAnalysis(true))
        assertEquals(TrackFileStatus.DAMAGED, TrackFileStatus.afterAnalysis(false))
    }

    @Test
    fun damagedStaysUntilTheFileChanges() {
        assertFalse(
            TrackFileStatus.shouldAnalyze(
                status = TrackFileStatus.DAMAGED,
                sizeBytes = 100L,
                modifiedMs = 50L,
                checkedSizeBytes = 100L,
                checkedModifiedMs = 50L,
                analysisState = "failed",
                musicalKey = null,
                peak = null,
            ),
        )
        assertTrue(
            TrackFileStatus.shouldAnalyze(
                status = TrackFileStatus.DAMAGED,
                sizeBytes = 120L,
                modifiedMs = 50L,
                checkedSizeBytes = 100L,
                checkedModifiedMs = 50L,
                analysisState = "failed",
                musicalKey = null,
                peak = null,
            ),
        )
        assertTrue(
            TrackFileStatus.shouldAnalyze(
                status = TrackFileStatus.DAMAGED,
                sizeBytes = 100L,
                modifiedMs = 80L,
                checkedSizeBytes = 100L,
                checkedModifiedMs = 50L,
                analysisState = "failed",
                musicalKey = null,
                peak = null,
            ),
        )
    }

    @Test
    fun loadGateAllowsOnlyOkTracks() {
        assertEquals(LoadGate.Allow, TrackLoadGate.decide(track(TrackFileStatus.OK)))
        assertEquals(LoadGate.Pending, TrackLoadGate.decide(track(TrackFileStatus.PENDING)))
        assertEquals(LoadGate.Damaged, TrackLoadGate.decide(track(TrackFileStatus.DAMAGED)))
        assertEquals(LoadGate.Unreadable, TrackLoadGate.decide(track(TrackFileStatus.OK).copy(readable = false)))
    }

    private fun track(status: String) = TrackEntity(
        id = "tablet:song",
        title = "Song",
        artist = "",
        fileName = "song.mp3",
        durationMs = 1_000L,
        source = "tablet",
        playUri = "content://song",
        folderUri = "tablet:library",
        driveFileId = null,
        downloaded = false,
        readable = true,
        sizeBytes = 100L,
        bpm = 120f,
        firstBeatMs = 0L,
        rms = 0.2f,
        analysisState = "ready",
        peak = 0.5f,
        musicalKey = "Am",
        fileStatus = status,
    )
}

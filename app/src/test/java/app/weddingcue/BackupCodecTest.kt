package app.weddingcue

import app.weddingcue.data.AnalysisBackup
import app.weddingcue.data.BackupCodec
import app.weddingcue.data.BackupDocument
import app.weddingcue.data.CueEntity
import app.weddingcue.data.FolderEntity
import app.weddingcue.data.PersistedSettings
import app.weddingcue.data.PlaylistBackup
import app.weddingcue.data.PlaylistEntity
import app.weddingcue.data.PlaylistEntryEntity
import app.weddingcue.data.QueueEntryEntity
import app.weddingcue.model.CrossfaderCurve
import app.weddingcue.model.KeyNotation
import app.weddingcue.model.MixerState
import app.weddingcue.model.OutputKind
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupCodecTest {
    @Test
    fun backupRoundTripKeepsSettingsListsCuesAndBeatData() {
        val original = BackupDocument(
            settings = PersistedSettings(
                language = "hu",
                darkTheme = false,
                keepAwake = true,
                runInBackground = false,
                outputKind = OutputKind.USB,
                outputDeviceId = 4,
                autoSync = true,
                playlistAutoMix = true,
                queueAutoMix = false,
                playlistOverlap = 12,
                queueOverlap = 3,
                autoGainDb = -8,
                smartCue = true,
                gateCue = true,
                isolator = true,
                masterControlsSystemVolume = true,
                mixer = MixerState(gainAutoA = false, gainKnobA = 0.25f, master = 0.4f),
                deckColorA = 0xFF112233.toInt(),
                deckColorB = 0xFF445566.toInt(),
                ejectLock = true,
                keyNotation = KeyNotation.CAMELOT,
                crossfaderCurve = CrossfaderCurve.FAST_CUT,
            ),
            folders = listOf(FolderEntity("content://folder", "Wedding")),
            cues = listOf(CueEntity("tablet:song", 2, 15_000L)),
            analysis = listOf(AnalysisBackup("tablet:song", 120f, 40L, 0.2f, "ready", "Am")),
            playlists = listOf(
                PlaylistBackup(
                    PlaylistEntity("list-1", "Arrival", 10L),
                    listOf(
                        PlaylistEntryEntity(
                            entryId = "entry-1",
                            playlistId = "list-1",
                            position = 0,
                            trackId = "tablet:song",
                            title = "Song",
                            artist = "",
                            fileName = "song.mp3",
                            durationMs = 180_000L,
                            playUri = null,
                            source = "tablet",
                        ),
                    ),
                ),
            ),
            queue = listOf(
                QueueEntryEntity(
                    entryId = "queue-1",
                    position = 0,
                    trackId = "drive:file",
                    title = "Queue song",
                    artist = "Artist",
                    fileName = "queue.wav",
                    durationMs = 90_000L,
                    playUri = "file://queue.wav",
                    source = "drive",
                ),
            ),
        )

        val restored = BackupCodec.decode(BackupCodec.encode(original))

        assertEquals("hu", restored.settings.language)
        assertEquals(false, restored.settings.darkTheme)
        assertEquals(true, restored.settings.keepAwake)
        assertEquals(false, restored.settings.runInBackground)
        assertEquals(OutputKind.USB, restored.settings.outputKind)
        assertEquals(12, restored.settings.playlistOverlap)
        assertEquals(3, restored.settings.queueOverlap)
        assertEquals(-8, restored.settings.autoGainDb)
        assertEquals(true, restored.settings.smartCue)
        assertEquals(true, restored.settings.gateCue)
        assertEquals(true, restored.settings.isolator)
        assertEquals(true, restored.settings.masterControlsSystemVolume)
        assertEquals(0xFF112233.toInt(), restored.settings.deckColorA)
        assertEquals(0xFF445566.toInt(), restored.settings.deckColorB)
        assertEquals(true, restored.settings.ejectLock)
        assertEquals(KeyNotation.CAMELOT, restored.settings.keyNotation)
        assertEquals(CrossfaderCurve.FAST_CUT, restored.settings.crossfaderCurve)
        assertEquals(0.25f, restored.settings.mixer.gainKnobA, 0.001f)
        assertEquals(0.4f, restored.settings.mixer.master, 0.001f)
        assertEquals("Wedding", restored.folders.single().name)
        assertEquals(15_000L, restored.cues.single().positionMs)
        assertEquals(120f, restored.analysis.single().bpm!!, 0.001f)
        assertEquals("Am", restored.analysis.single().musicalKey)
        assertEquals("Arrival", restored.playlists.single().playlist.name)
        assertNull(restored.playlists.single().entries.single().playUri)
        assertEquals("queue.wav", restored.queue.single().fileName)
        assertEquals("file://queue.wav", restored.queue.single().playUri)
    }

    @Test
    fun oldBackupWithoutFileStatusImportsAsPending() {
        val encoded = JSONObject(BackupCodec.encode(minimalBackup().copy(
            analysis = listOf(AnalysisBackup("tablet:song", 120f, 40L, 0.2f, "ready", "Am")),
        )))
        val analysis = encoded.getJSONArray("analysis").getJSONObject(0)
        analysis.remove("fileStatus")
        analysis.remove("fileStatusReason")
        val restored = BackupCodec.decode(encoded.toString())
        assertEquals("pending", restored.analysis.single().fileStatus)
    }

    @Test
    fun oldBackupWithRemovedTempoPathKeysStillImports() {
        val encoded = JSONObject(BackupCodec.encode(minimalBackup()))
        val settings = encoded.getJSONObject("settings")
        settings.put("audioTrackTempo", false)
        settings.put("audioTrackTempoChosen", true)
        val restored = BackupCodec.decode(encoded.toString())
        assertEquals("system", restored.settings.language)
        assertEquals(true, restored.settings.darkTheme)
        assertEquals(0, restored.folders.size)
    }

    private fun minimalBackup() = BackupDocument(
        settings = PersistedSettings.factory(),
        folders = emptyList(),
        cues = emptyList(),
        analysis = emptyList(),
        playlists = emptyList(),
        queue = emptyList(),
    )
}

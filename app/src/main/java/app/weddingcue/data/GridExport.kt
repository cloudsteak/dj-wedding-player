package app.weddingcue.data

import android.content.Context
import java.io.File

object GridExport {
    fun write(context: Context, tracks: List<TrackEntity>): File {
        val file = File(context.filesDir, "grids.csv")
        val text = buildString {
            appendLine("path,bpm,firstBeatMs,downbeatBeatIndex,tempoStable")
            for (track in tracks) {
                val path = (track.playUri ?: track.fileName).replace(',', ' ')
                append(path)
                append(',')
                append(track.bpm ?: "")
                append(',')
                append(track.firstBeatMs ?: "")
                append(',')
                append(track.downbeatBeatIndex)
                append(',')
                append(track.tempoStable)
                appendLine()
            }
        }
        file.writeText(text)
        return file
    }
}

package app.weddingcue.data

/**
 * Library playable status. PENDING until a successful analysis, OK when the
 * native load decoder played the whole file, DAMAGED when analysis failed.
 */
object TrackFileStatus {
    const val PENDING = "pending"
    const val OK = "ok"
    const val DAMAGED = "damaged"
    const val VERSION = 1

    fun normalize(value: String?): String = when (value) {
        OK, DAMAGED, PENDING -> value
        else -> PENDING
    }

    fun afterAnalysis(success: Boolean): String = if (success) OK else DAMAGED

    fun fileChanged(
        sizeBytes: Long,
        modifiedMs: Long,
        checkedSizeBytes: Long,
        checkedModifiedMs: Long,
    ): Boolean = sizeBytes != checkedSizeBytes || modifiedMs != checkedModifiedMs

    /** DAMAGED stays until the file size or modified time changes. */
    fun shouldAnalyze(
        status: String,
        sizeBytes: Long,
        modifiedMs: Long,
        checkedSizeBytes: Long,
        checkedModifiedMs: Long,
        analysisState: String,
        musicalKey: String?,
        peak: Float?,
    ): Boolean {
        val current = normalize(status)
        if (current == DAMAGED) {
            return fileChanged(sizeBytes, modifiedMs, checkedSizeBytes, checkedModifiedMs)
        }
        if (current == PENDING) return true
        return analysisState != "ready" || musicalKey == null || peak == null
    }
}

enum class LoadGate {
    Allow,
    Pending,
    Damaged,
    Unreadable,
}

object TrackLoadGate {
    fun decide(track: TrackEntity?): LoadGate {
        if (track == null || track.playUri.isNullOrBlank() || !track.readable) {
            return LoadGate.Unreadable
        }
        return when (TrackFileStatus.normalize(track.fileStatus)) {
            TrackFileStatus.OK -> LoadGate.Allow
            TrackFileStatus.DAMAGED -> LoadGate.Damaged
            else -> LoadGate.Pending
        }
    }
}

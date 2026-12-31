package app.weddingcue

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object AppVersion {
    private val localStamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun commitLabel(hash: String, dirty: Boolean): String {
        if (hash.isBlank() || hash == "unknown") return "unknown"
        return if (dirty) "$hash+dirty" else hash
    }

    fun formatBuildTime(isoInstant: String, zone: ZoneId = ZoneId.systemDefault()): String {
        return try {
            Instant.parse(isoInstant).atZone(zone).format(localStamp)
        } catch (_: Exception) {
            isoInstant.ifBlank { "unknown" }
        }
    }

    fun copyLine(
        versionName: String,
        versionCode: Int,
        buildType: String,
        hash: String,
        dirty: Boolean,
        buildTime: String,
    ): String {
        return "WeddingCue $versionName (build $versionCode, $buildType, ${commitLabel(hash, dirty)}, $buildTime)"
    }
}

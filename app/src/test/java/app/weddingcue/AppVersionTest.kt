package app.weddingcue

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

class AppVersionTest {
    @Test
    fun copyLineClean() {
        assertEquals(
            "WeddingCue 1.0.0 (build 123, release, a1b2c3d, 2026-12-31 07:30)",
            AppVersion.copyLine("1.0.0", 123, "release", "a1b2c3d", false, "2026-12-31 07:30"),
        )
        assertEquals("a1b2c3d", AppVersion.commitLabel("a1b2c3d", false))
    }

    @Test
    fun copyLineDirty() {
        assertEquals(
            "WeddingCue 1.0.0 (build 123, release, a1b2c3d+dirty, 2026-12-31 07:30)",
            AppVersion.copyLine("1.0.0", 123, "release", "a1b2c3d", true, "2026-12-31 07:30"),
        )
        assertEquals("a1b2c3d+dirty", AppVersion.commitLabel("a1b2c3d", true))
    }

    @Test
    fun copyLineUnknownHash() {
        assertEquals("unknown", AppVersion.commitLabel("unknown", true))
        assertEquals("unknown", AppVersion.commitLabel("", false))
        assertEquals(
            "WeddingCue 1.0.0 (build 1, debug, unknown, 2026-12-31 07:30)",
            AppVersion.copyLine("1.0.0", 1, "debug", "unknown", true, "2026-12-31 07:30"),
        )
    }

    @Test
    fun formatBuildTimeUsesGivenZone() {
        assertEquals(
            "2026-12-31 07:30",
            AppVersion.formatBuildTime("2026-12-31T06:30:00Z", ZoneOffset.ofHours(1)),
        )
    }
}

package receptor.core.cli

import java.time.ZoneId
import receptor.core.prefs.StoredHealthTime
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredHealthTimeTest {
    @Test fun healthTimesKeepRelativeAbsoluteInvalidAndMissingFallbackOrder() {
        val rows = listOf(null, "", "bad", "0", "1h", "-1h", "2026-01-02", "2026-01-02T03:04", "2026-01-02T03:04:05Z", "9223372036854775808h")
        for (stored in rows) {
            var reads = 0
            val trace = mutableListOf<String>()
            val actual = StoredHealthTime.parse(stored, { trace += "clock"; 1_000_000L + reads++ }, { trace += "zone"; ZoneId.of("UTC") }) {}
            val valid = stored in listOf("1h", "2026-01-02", "2026-01-02T03:04", "2026-01-02T03:04:05Z")
            val expected = when (stored) {
                "1h" -> -2_600_000L
                "2026-01-02" -> 1_767_312_000_000L
                "2026-01-02T03:04" -> 1_767_323_040_000L
                "2026-01-02T03:04:05Z" -> 1_767_323_045_000L
                null -> 1_000_000L
                else -> 1_000_001L
            }
            assertEquals(expected, actual)
            assertEquals(when { stored == null -> listOf("clock"); valid -> listOf("clock", "zone"); else -> listOf("clock", "zone", "clock") }, trace)
        }
    }

    @Test fun invalidHealthTimesRecordStableEventsAndUseAFreshFallbackClock() {
        val events = mutableListOf<String>()
        var now = 1L
        assertEquals(2L, StoredHealthTime.parse("private", { now++ }, { ZoneId.of("UTC") }, events::add))
        assertEquals(listOf("Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid stored health time"), events)
    }
}

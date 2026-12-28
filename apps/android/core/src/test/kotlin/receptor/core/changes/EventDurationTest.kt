package receptor.core.changes

import kotlin.test.Test
import kotlin.test.assertEquals

class EventDurationTest {
    @Test fun `durations are read in every form calendars write`() {
        val hourMs = 3_600_000L
        val written = mapOf("P3600S" to hourMs, "PT1H30M" to hourMs * 3 / 2, "P1D" to hourMs * 24, "P1W" to hourMs * 168, "+PT15M" to hourMs / 4, null to null, "soon" to null)
        assertEquals(written, written.mapValues { (text, _) -> EventDuration.findMs(text) })
    }

    @Test fun `built durations read back as the same length`() {
        assertEquals("P5400S", EventDuration.build(EventTiming(0, 5_400_000, false, "UTC")))
        assertEquals("P2D", EventDuration.build(EventTiming(0, 172_800_000, true, "UTC")))
    }
}

package receptor.core.changes

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class ItemTimeTextTest {
    private val text = ItemTimeText(ZoneId.of("Europe/London"), Locale.UK, is24Hour = true)

    private fun startText(start: String): String {
        val startMs = Instant.parse(start).toEpochMilli()
        return text.buildStart(EventTiming(startMs, startMs + 3_600_000, isAllDay = false, "Europe/London"))
    }

    @Test fun `a clock time that happens twice names its offset, zero included`() {
        assertEquals("Sun 31 Oct 2027, 01:30 (UTC+01:00)", startText("2027-10-31T00:30:00Z"))
        assertEquals("Sun 31 Oct 2027, 01:30 (UTC+00:00)", startText("2027-10-31T01:30:00Z"))
        assertEquals("Sun 31 Oct 2027, 02:30", startText("2027-10-31T02:30:00Z"))
    }
}

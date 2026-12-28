package receptor.core.events

import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CronTest {
    @Test fun malformedStepsAndRangesAreRejected() {
        for (field in listOf("*/x", "*/", "*/5/2", "*/0", "*/-1", "1-3-5")) {
            assertFailsWith<IllegalArgumentException>(field) { Cron.parse("$field * * * *") }
        }
    }

    @Test fun `restricted day fields match either the month day or the weekday`() {
        val cron = Cron.parse("0 9 15 * mon")
        assertEquals(time("2026-10-15T09:00Z"), cron.next(time("2026-10-14T10:00Z")))
        assertEquals(time("2026-10-19T09:00Z"), cron.next(time("2026-10-15T09:00Z")))
    }

    @Test fun `next skips the current matching minute`() {
        val cron = Cron.parse("* * * * *")
        assertEquals(time("2026-10-14T08:01Z"), cron.next(time("2026-10-14T08:00Z")))
        assertEquals(time("2026-10-14T08:01Z"), cron.next(time("2026-10-14T08:00:30Z")))
    }

    @Test fun `an impossible date has no next occurrence`() {
        assertNull(Cron.parse("0 0 31 feb *").next(time("2026-10-14T08:00Z")))
    }

    @Test fun `next stops searching after five years`() {
        assertNull(Cron.parse("0 0 29 feb *").next(time("2096-03-01T00:00Z")))
    }

    private fun time(text: String) = ZonedDateTime.parse(text)
}

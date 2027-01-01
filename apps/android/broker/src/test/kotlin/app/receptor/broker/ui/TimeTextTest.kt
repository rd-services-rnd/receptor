package app.receptor.broker.ui

import app.receptor.broker.StringsXml
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimeTextTest {
    private fun clockOnDay(t: Long) = buildClockOnDay(t, "09:12") { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    @Test fun aTimeTodayShowsOnlyTheClock() {
        assertEquals("09:12", clockOnDay(System.currentTimeMillis()))
    }

    @Test fun aTimeOnAnEarlierDayAlsoShowsTheDate() {
        val threeDaysAgo = System.currentTimeMillis() - 3 * 86_400_000L
        assertEquals("09:12 on ${date(threeDaysAgo)}", clockOnDay(threeDaysAgo))
    }

    private fun text(id: Int, args: List<Any>) = StringsXml.getText(id).format(*args.toTypedArray())

    @Test fun agesReadAsWords() {
        val now = System.currentTimeMillis()
        assertEquals("just now", ago(now, ::text))
        assertEquals("5 min ago", ago(now - 5 * 60_000L - 500, ::text))
        assertEquals("yesterday", dayWord(now - 86_400_000L, ::text))
        assertEquals("Yesterday", dayHeading(now - 86_400_000L, ::text))
        assertEquals("Today", dayHeading(now, ::text))
    }

    @Test fun lastSeenUsesTheSuppliedDayForBothTodayAndTheYear() {
        val day = LocalDate.of(2026, 12, 12)
        val seen = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertTrue(isToday(seen, day))
        assertFalse(isToday(seen, day.plusDays(1)))
        assertFalse(date(seen, day.plusDays(1)).contains("2026"))
        assertTrue(date(seen, day.plusYears(1)).contains("2026"))
    }

    @Test fun spansCountOneApartFromMany() {
        assertEquals("59 s", span(59_000, ::text))
        assertEquals("59 min", span(59 * 60_000L, ::text))
        assertEquals("1 hour", span(3_600_000, ::text))
        assertEquals("3 hours", span(3 * 3_600_000L, ::text))
        assertEquals("1 day", span(86_400_000, ::text))
        assertEquals("2 days", span(2 * 86_400_000L, ::text))
    }
}

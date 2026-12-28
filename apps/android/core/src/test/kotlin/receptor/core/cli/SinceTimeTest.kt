package receptor.core.cli

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.cli.SinceTime
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText

class SinceTimeTest {
    @Test fun keepsTimeValuesAndErrorsAcrossZonesClocksAndOverflow() {
        val texts = listOf("", "bad", "0", "1h", " 2H ", "0s", "-1h", "1.5h", "999999999h", "9223372036854775807h", "9223372036854775808h",
            "2026-11-01", " 2026-11-01 ", "2026-11-01T08:30", "2026-11-01T08:30:00.123456", "2026-11-01T08:30:00.123456Z", "2026-11-01T08:30:00+11:00",
            "2026-11-01T08:30+11:00", "2026-11-01T08:30-04:00", "2026-11-01T08:30+05:45", "2026-11-01T08:30Z",
            " 2026-11-01T08:30:00.123456+05:45 ", "2026-11-01T08:30+11:22:33", "2026-11-01T08:30+25:00", "2026-11-01T08:30+11",
            "2026-03-08T02:30", "2026-11-01T01:30", "+999999999-01-01", "+999999999-01-01T12:00", "+999999999-01-01T12:00:00Z")
        val table = CaseTable("text", "now", "zone")
        for (text in texts) for (now in listOf(0L, 1_800_000_000_000L, Long.MIN_VALUE, Long.MAX_VALUE)) {
            for (zone in listOf("UTC", "Australia/Sydney", "America/New_York", "Pacific/Apia").map(ZoneId::of)) {
                val expected = snapshot { Times.since(text, now, zone, recordInputFailure = {}) }
                val actual = snapshot { SinceTime.parse(text, recordInputFailure = {}).toInstant({ now }, { zone }).toEpochMilli() }
                assertEquals(expected, actual, "$text / $now / $zone")
                table.add(actual, text, now, zone)
            }
        }
        ExpectedText.requireMatch(this, "since-times.txt", table.render())
    }

    private fun snapshot(block: () -> Long): String = try {
        block().toString()
    } catch (failure: Exception) {
        "${failure.javaClass.simpleName}: ${failure.message}"
    }
}

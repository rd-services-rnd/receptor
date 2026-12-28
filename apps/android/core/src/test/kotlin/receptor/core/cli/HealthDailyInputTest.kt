package receptor.core.cli

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.cli.health.HealthDailyInput
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText

class HealthDailyInputTest {
    private val types = linkedSetOf("steps", "distance", "active_calories", "total_calories", "floors", "sleep", "heart_rate", "resting_heart_rate", "weight", "hydration")
    private val options = listOf("since", "until").map { Opt(it, "DATE", "") }
    private val nowMs = 1_800_000_000_000L

    @Test fun keepsNamesDatesRangeErrorsAndOffsetTimes() {
        val values = listOf<String?>(null, "", "bad", "1h", "7d", "0s", "2026-11-01", " 2026-11-01 ", "2026-11-01T08:30", "2026-11-01T08:30+11:00", "2026-11-01T08:30:00.123456-04:00", "2025-01-01", "2026-01-02", "2024-12-31", "+999999999-01-01")
        val table = CaseTable("zone", "--since", "--until")
        for (zone in listOf("UTC", "Australia/Sydney", "America/New_York", "Pacific/Apia").map(ZoneId::of)) {
            for (since in values) for (until in values) {
                val args = Args.parse(listOf("steps") + listOfNotNull(since?.let { "--since=$it" }, until?.let { "--until=$it" }), options)
                val result = snapshot { range(args, zone) }
                table.add(result, zone, since, until)
            }
        }
        val types = CaseTable("arguments")
        for (names in listOf(emptyList(), listOf(""), listOf("unknown"), listOf("steps"), listOf("weight", "extra"))) {
            types.add(snapshot { name(Args.parse(names, options)) }, names)
        }
        ExpectedText.requireMatch(this, "health-daily.txt", types.render() + "\n" + table.render())
    }

    @Test fun keptFailuresRecordStableEventsForFieldsAndTimeFallbacks() {
        val events = mutableListOf<String>()
        val input = HealthDailyInput.parse(Args.parse(listOf("unknown", "--since=bad", "--until=worse"), options), types, events::add)
        assertEquals("unknown", input.name)
        assertEquals(true, input.type.isFailure)
        assertEquals(listOf("Invalid command arguments", "Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid command arguments", "Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid command arguments"), events)
    }

    private fun name(args: Args): String = HealthDailyInput.parse(args, types) {}.type.getOrThrow().name

    private fun range(args: Args, zone: ZoneId): Pair<LocalDate, LocalDate> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val range = HealthDailyInput.parse(args, types) {}.toRange(today, zone, { nowMs }, { zone })
        return range.first to range.last
    }

    private fun snapshot(block: () -> Any?): String = try {
        block().toString()
    } catch (failure: Exception) {
        listOfNotNull(failure.javaClass.simpleName, (failure as? CommandFailure)?.code?.let { "exit $it" }, failure.message).joinToString(": ")
    }
}

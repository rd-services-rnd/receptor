package receptor.core.cli

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SinceInputTest {
    private val now = 1_800_000_000_000L
    private val zone = ZoneId.of("UTC")
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf(Opt("since", "WHEN", "")))
    private fun since(args: Args, defaultMs: Long): Long = SinceInput.parse(args) {}.getOrThrow().toEpochMillis({ defaultMs }, { now }, { zone })

    @Test fun keepsEachCallersDefaultAndLastOption() {
        for (defaultMs in listOf(0L, now - 3_600_000, now - 86_400_000, 1_799_971_200_000L)) {
            assertEquals(defaultMs, since(args(), defaultMs))
            assertEquals(now - 7_200_000, since(args("--since=bad", "--since=2h"), defaultMs))
            assertEquals(0L, since(args("--since=1970-01-01"), defaultMs))
        }
    }

    @Test fun keepsExactTimeErrorsAndSequenceNumbersAreNotTimes() {
        for (text in listOf("", "0", "bad")) {
            assertEquals("'$text' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00", assertFailsWith<UsageException> { since(args("--since=$text"), 0) }.message)
        }
    }
    @Test fun keepsClockAndDefaultEvaluationAtUseAndRecordsParseFailures() {
        val events = mutableListOf<String>()
        val invalid = SinceInput.parse(args("--since=private"), events::add)
        assertEquals(true, invalid.isFailure)
        assertEquals(listOf("Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid command arguments"), events)
        val relative = SinceInput.parse(args("--since=2h"), events::add).getOrThrow()
        assertEquals(now - 7_200_000, relative.toEpochMillis({ error("Unused default") }, { now }, { zone }))
        val default = SinceInput.parse(args(), events::add).getOrThrow()
        assertEquals(7L, default.toEpochMillis({ 7L }, { error("Unused clock") }, { error("Unused zone") }))
    }
}


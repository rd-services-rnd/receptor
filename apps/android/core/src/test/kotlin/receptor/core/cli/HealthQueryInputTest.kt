package receptor.core.cli

import receptor.core.cli.health.HealthQueryInput
import receptor.core.Exit
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFailsWith

class HealthQueryInputTest {
    private val nowMs = 1_800_000_000_000L
    private val zone = ZoneId.of("UTC")
    private val options = listOf("since", "until", "id", "limit").map { Opt(it, "VALUE", "") }
    private val types = setOf("weight", "steps")
    private fun args(vararg argv: String) = Args.parse(argv.toList(), options)

    private fun readName(args: Args) = HealthQueryInput.parseRead(args, types) {}.type.getOrThrow().name
    private fun readSince(args: Args) = HealthQueryInput.parseRead(args, types) {}.since.getOrThrow().toInstant({ nowMs }, { zone }).toEpochMilli()
    private fun deleteRange(args: Args): Pair<Long, Long> {
        val target = HealthQueryInput.parseDelete(args) {}.target as HealthQueryInput.DeleteTarget.Range
        return target.from.getOrThrow().toInstant({ nowMs }, { zone }).toEpochMilli() to target.until.getOrThrow().toEpochMillis({ nowMs }, { zone })
    }

    @Test fun readKeepsNameErrorsDefaultsAndRelativeTimes() {
        assertEquals("missing record type (see 'receptor health types')", assertFailsWith<UsageException> { readName(args()) }.message)
        val unknown = assertFailsWith<CommandFailure> { readName(args("unknown", "--since=bad", "--limit=bad")) }
        assertEquals(Exit.USAGE, unknown.code)
        assertEquals("unknown type 'unknown'; see 'receptor health types'", unknown.message)
        assertEquals("steps", readName(args("steps")))
        assertEquals(nowMs - 86_400_000, readSince(args("weight")))
        assertEquals(nowMs - 7_200_000, readSince(args("weight", "--since=2h")))
        assertEquals("'bad' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00", assertFailsWith<UsageException> { readSince(args("weight", "--since=bad")) }.message)
    }

    @Test fun deleteKeepsDateLengthInclusionUnboundedUntilAndOverflow() {
        val from = Times.since("2026-11-01", nowMs, zone, recordInputFailure = {})
        val until = Times.since("2026-11-02", nowMs, zone, recordInputFailure = {})
        assertEquals(from to until + 86_400_000, deleteRange(args("--since=2026-11-01", "--until=2026-11-02")))
        assertEquals(from to until, deleteRange(args("--since=2026-11-01", "--until= 2026-11-02 ")))
        assertEquals(from to Long.MAX_VALUE, deleteRange(args("--since=2026-11-01")))
        assertEquals(nowMs - 3_600_000 to nowMs - 60_000, deleteRange(args("--since=1h", "--until=1m")))
        val large = "999999999h"
        assertEquals(from to (Times.since(large, nowMs, zone, recordInputFailure = {}) + 86_400_000), deleteRange(args("--since=2026-11-01", "--until=$large")))
    }

    @Test fun deleteKeepsExactMissingRangeAndSinceBeforeUntilErrors() {
        assertEquals("give --id (repeatable) or --since and --until", assertFailsWith<CommandFailure> { deleteRange(args("--until=bad")) }.message)
        assertEquals("'bad' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00", assertFailsWith<UsageException> { deleteRange(args("--since=bad", "--until=worse")) }.message)
    }

    @Test fun explicitIdsKeepOrderDuplicatesAndEmptyValuesAndIgnoreBadDates() {
        val failures = mutableListOf<String>()
        val input = HealthQueryInput.parseDelete(args("weight", "--id= a ", "--id=", "--id= a ", "--since=bad", "--until=bad"), failures::add)
        assertEquals("weight", input.type.getOrThrow().key)
        assertEquals(3, input.idCount)
        assertEquals(listOf(" a ", "", " a "), assertIs<HealthQueryInput.DeleteTarget.Ids>(input.target).values)
        assertEquals(emptyList(), failures)
    }

    @Test fun keptQueryFailuresRecordStableEventsWithoutInputText() {
        val failures = mutableListOf<String>()
        val read = HealthQueryInput.parseRead(args("unknown", "--since=bad"), types, failures::add)
        assertEquals("unknown", read.name)
        assertEquals(true, read.type.isFailure)
        assertEquals(true, read.since.isFailure)
        val delete = HealthQueryInput.parseDelete(args("unknown", "--since=bad", "--until=bad"), failures::add)
        assertEquals(true, delete.type.isFailure)
        assertEquals(true, assertIs<HealthQueryInput.DeleteTarget.Range>(delete.target).from.isFailure)
        assertEquals(listOf("Invalid command arguments", "Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid command arguments", "Invalid command arguments", "Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid command arguments", "Time format probe failed", "Time format fallback failed", "Time format fallback failed", "Invalid command arguments"), failures)
    }
}

package receptor.core.cli

import receptor.core.Exit
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EventInputTest {
    private val now = 1_800_000_000_000L
    private val zone = ZoneId.of("UTC")
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf("since", "type", "match", "timeout").map { Opt(it, "VALUE", "") })
    private fun start(args: Args): Pair<Long, Long> = when (val input = EventInput.parseList(args) {}.start.getOrThrow()) {
        is EventInput.Start.Sequence -> input.after to 0L
        is EventInput.Start.Time -> 0L to input.since.toInstant({ now }, { zone }).toEpochMilli()
    }
    private fun after(args: Args) = when (val input = EventInput.parseWait(args) {}.after.getOrThrow()) {
        EventInput.After.Latest -> 42L
        is EventInput.After.Sequence -> input.value
    }
    private fun timeoutMs(args: Args) = EventInput.parseWait(args) {}.timeoutMs.getOrThrow()
    private fun filter(args: Args) = EventInput.parseList(args) {}.filter.getOrThrow()

    @Test fun listPrefersSequenceNumbersAndKeepsRelativeTimeAndDefault() {
        assertEquals(0L to now - 3_600_000, start(args()))
        for (value in listOf("0", "-3", "+7", Long.MAX_VALUE.toString())) assertEquals(value.toLong() to 0L, start(args("--since=$value")))
        assertEquals(0L to now - 7_200_000, start(args("--since=2h")))
        assertEquals(0L to 0L, start(args("--since=1970-01-01")))
        assertEquals("'bad' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00", assertFailsWith<UsageException> { start(args("--since=bad")) }.message)
    }

    @Test fun waitAcceptsOnlySequencesAndUsesLastSequenceByDefault() {
        assertEquals(42L, after(args()))
        assertEquals(-7L, after(args("--since=-7")))
        for (value in listOf("", "2h", " 1 ", "9223372036854775808")) {
            val failure = assertFailsWith<CommandFailure> { after(args("--since=$value")) }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals("--since takes a sequence number here", failure.message)
        }
    }

    @Test fun waitKeepsTimeoutDefaultClampsAndWholeNumberText() {
        assertEquals(100_000L, timeoutMs(args()))
        for ((value, expected) in listOf("-1" to 1000L, "0" to 1000L, "3001" to 3_000_000L)) assertEquals(expected, timeoutMs(args("--timeout=$value")))
        assertEquals("--timeout needs a whole number, got 'bad'", assertFailsWith<UsageException> { timeoutMs(args("--timeout=bad")) }.message)
    }

    @Test fun keepsRepeatedFiltersAndExactMatchRefusal() {
        assertEquals("", filter(args()).toString())
        assertEquals("name=first name!=second text~Parcel", filter(args("--match=name=first", "--match=name!=second", "--match=text~Parcel")).toString())
        val failure = assertFailsWith<CommandFailure> { filter(args("--match=bad")) }
        assertEquals(Exit.USAGE, failure.code)
        assertEquals("'bad' isn't key=value, key!=value or key~text", failure.message)
    }
    @Test fun keepsTypeAndRecordsEveryDeferredFailureWithoutInputText() {
        val events = mutableListOf<String>()
        val listing = EventInput.parseList(args("--since=private", "--match=private", "--type=first", "--type="), events::add)
        assertEquals("", listing.type)
        assertEquals(true, listing.start.isFailure)
        assertEquals(true, listing.filter.isFailure)
        val waiting = EventInput.parseWait(args("--since=private", "--timeout=private", "--match=private"), events::add)
        assertEquals(null, waiting.type)
        assertEquals(true, waiting.after.isFailure)
        assertEquals(true, waiting.timeoutMs.isFailure)
        assertEquals(true, waiting.filter.isFailure)
        assertEquals(listOf("Time format probe failed", "Time format fallback failed", "Time format fallback failed") + List(5) { "Invalid command arguments" }, events)
    }
}


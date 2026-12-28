package receptor.core.cli

import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocationInputTest {
    private val options = listOf(Opt("power", "QUALITY", ""), Opt("timeout", "SECONDS", ""))
    private fun args(vararg argv: String) = Args.parse(argv.toList(), options)
    private fun quality(args: Args) = LocationInput.parse(args) {}.quality.getOrThrow().name
    private fun timeoutMs(args: Args) = LocationInput.parse(args) {}.timeoutMs.getOrThrow()

    @Test fun keepsQualitySpellingDefaultAndLastValue() {
        assertEquals("HIGH", quality(args()))
        assertEquals("LOW", quality(args("--power=high", "--power=low")))
        assertEquals("BALANCED", quality(args("--power=balanced")))
        for (raw in listOf("", "HIGH", " low ", "bad")) {
            val failure = assertFailsWith<CommandFailure> { quality(args("--power=$raw", "--timeout=bad")) }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals("--power is high, balanced or low", failure.message)
        }
    }

    @Test fun keepsTimeoutDefaultsClampsAndExactWholeNumberErrors() {
        assertEquals(30_000L, timeoutMs(args()))
        for ((raw, expected) in listOf("-1" to 1000L, "0" to 1000L, "300" to 300_000L, "2147483647" to 300_000L)) {
            assertEquals(expected, timeoutMs(args("--timeout=$raw")))
        }
        for (raw in listOf("", " 1 ", "1s", "2147483648")) {
            assertEquals("--timeout needs a whole number, got '$raw'", assertFailsWith<UsageException> { timeoutMs(args("--timeout=$raw")) }.message)
        }
    }

    @Test fun keptFailuresUseStableEventsForEachInvalidField() {
        val failures = mutableListOf<String>()
        val input = LocationInput.parse(args("--power=bad", "--timeout=bad"), failures::add)
        assertEquals(true, input.quality.isFailure)
        assertEquals(true, input.timeoutMs.isFailure)
        assertEquals(List(2) { "Invalid command arguments" }, failures)
    }
}

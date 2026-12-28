package receptor.core.cli.screen

import receptor.core.cli.Args
import receptor.core.cli.CommandFailure
import receptor.core.cli.UsageException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScreenArgumentTest {
    @Test fun screenDurationsKeepTheirAcceptedFormsAndClamps() {
        val cases = listOf(
            null to 5000L, "" to null, " 1.5S " to 1500L, "500ms" to 500L,
            "1.5ms" to null, "2m" to 120000L, "2h" to null, "3" to 3000L,
            "-1s" to 0L, "999999s" to 600000L, "NaN" to null,
            "Infinity" to null, "7d" to null, "7f" to null, "7ds" to null, ".5" to 500L, "+2s" to 2000L, "5 ms" to null,
        )
        cases.forEach { (raw, expected) ->
            if (expected != null) assertEquals(expected, ScreenDuration.parse(raw, 5000), raw)
            else assertEquals("durations look like 5s, 500ms or 2m", assertFailsWith<UsageException>(raw) { ScreenDuration.parse(raw, 5000) }.message)
        }
    }

    @Test fun pointsKeepWhitespaceSignsAndExactFailure() {
        listOf("1,2" to (1 to 2), " -1, +2 " to (-1 to 2), "2147483647,-2147483648" to (Int.MAX_VALUE to Int.MIN_VALUE)).forEach { (raw, expected) ->
            assertEquals(expected, point(raw))
        }
        listOf("", "1", "1,2,3", "1,", "1.0,2", "2147483648,2").forEach { raw ->
            val failure = assertFailsWith<CommandFailure>(raw) { point(raw) }
            assertEquals(2, failure.code)
            assertEquals("points look like 540,1200", failure.message)
            assertEquals(null, failure.reason)
        }
    }

    @Test fun selectorKeepsEmptyMeaningAndLastNthValue() {
        val roleOnly = selector(listOf("--role", "button", "--nth", "0"))
        assertEquals(true, roleOnly.empty)
        assertEquals(0, roleOnly.nth)
        val selected = selector(listOf("--text", "", "--contains", "label", "--nth=bad", "--nth=-2"))
        assertEquals(false, selected.empty)
        assertEquals("says \"\"contains \"label\"", selected.describe())
        assertEquals(-2, selected.nth)
        assertEquals("--nth needs a whole number, got 'bad'", assertFailsWith<UsageException> { selector(listOf("--nth=bad")) }.message)
    }

    private fun point(raw: String): Pair<Int, Int> = ScreenPoint.parse(raw).let { it.x to it.y }

    private fun selector(argv: List<String>): Selector = Selector.parse(Args.parse(argv, Selector.OPTIONS))
}

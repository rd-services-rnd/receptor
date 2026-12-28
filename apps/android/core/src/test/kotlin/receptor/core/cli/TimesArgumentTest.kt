package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TimesArgumentTest {
    @Test fun durationsKeepWholeUnitsAndRejectOverflow() {
        mapOf("30" to 30000L, " 2H " to 7200000L, "0" to 0L, "7d" to 604800000L, "9223372036854775s" to 9223372036854775000L).forEach { (raw, expected) ->
            assertEquals(expected, Times.duration(raw), raw)
        }
        listOf("-1s", "1.5s", "1ms", "").forEach { raw ->
            assertEquals("'$raw' isn't a duration like 30m, 2h or 7d", assertFailsWith<UsageException>(raw) { Times.duration(raw) }.message)
        }
        for (raw in listOf("9223372036854775808s", "9223372036854776s", "18446744073709552s", "106751991168d")) {
            assertFailsWith<UsageException>(raw) { Times.duration(raw) }
        }
    }
}

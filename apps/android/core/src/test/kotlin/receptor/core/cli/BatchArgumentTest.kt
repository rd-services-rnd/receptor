package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BatchArgumentTest {
    @Test fun batchWordsKeepQuotingEscapesEmptyWordsAndLiteralExpansion() {
        val cases = mapOf(
            "sms send Sam 'two words'" to listOf("sms", "send", "Sam", "two words"),
            "a\"b c\"d '' \"\"" to listOf("ab cd", "", ""),
            "one\\ two \"a\\\"b\"" to listOf("one two", "a\"b"),
            "\$HOME foo;bar \\; trail\\" to listOf("\$HOME", "foo;bar", ";", "trail\\"),
            "  \t " to emptyList(),
        )
        cases.forEach { (raw, expected) -> assertEquals(expected, BatchWords.parse(raw), raw) }
    }

    @Test fun batchWordsKeepExactErrorsAndFirstUnclosedQuote() {
        val cases = mapOf(
            "a 'open" to "a ' quote isn't closed",
            "a \"open" to "a \" quote isn't closed",
            "a ; b" to "';' isn't allowed: steps are receptor arguments, not shell",
            "a | b" to "'|' isn't allowed: steps are receptor arguments, not shell",
            "'open \"" to "a ' quote isn't closed",
        )
        cases.forEach { (raw, expected) ->
            assertEquals(expected, assertFailsWith<IllegalArgumentException>(raw) { BatchWords.parse(raw) }.message)
        }
    }
}

package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BatchInputTest {
    private val failures = mutableListOf<String>()
    private fun parse(text: String) = BatchInput.parse(text.toByteArray(), failures::add)

    @Test fun blankAndOversizedBatchesKeepTheirExactErrors() {
        assertEquals("no steps: give one receptor command per line on stdin", assertFailsWith<UsageException> { parse("\n # comment\n \t") }.message)
        assertEquals(50, parse(List(50) { "status" }.joinToString("\n")).steps.size)
        assertEquals("at most 50 steps in one batch (this has 51)", assertFailsWith<UsageException> { parse(List(51) { "status" }.joinToString("\n")) }.message)
        assertEquals(emptyList(), failures)
    }

    @Test fun commentsAndOptionalPrefixAreRemovedBeforeStepsAreChecked() {
        val input = parse("# comment\n\n receptor sms send Sam 'two words'\r\n status #literal\n")
        assertEquals(listOf("sms", "send", "Sam", "two words"), input.steps[0].getOrThrow())
        assertEquals(listOf("status", "#literal"), input.steps[1].getOrThrow())
        assertEquals(emptyList(), failures)
    }

    @Test fun laterFailuresAreKeptBehindChecksOfEarlierStepsAndLoggedOnce() {
        val input = parse("status\n app launch 'open\n batch\n")
        assertEquals(listOf("status"), input.steps[0].getOrThrow())
        assertEquals("step 2: a ' quote isn't closed", assertFailsWith<UsageException> { input.steps[1].getOrThrow() }.message)
        assertEquals("step 3: a batch can't contain another batch", assertFailsWith<UsageException> { input.steps[2].getOrThrow() }.message)
        assertEquals(List(2) { "Invalid command arguments" }, failures)
    }

    @Test fun malformedUtf8KeepsReplacementDecoding() {
        val input = BatchInput.parse(byteArrayOf(0xC3.toByte()), failures::add)
        assertEquals(listOf("\uFFFD"), input.steps.single().getOrThrow())
    }
}

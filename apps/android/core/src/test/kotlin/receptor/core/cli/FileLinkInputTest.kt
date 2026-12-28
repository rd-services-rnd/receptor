package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class FileLinkInputTest {
    private val context = ArgumentContext("/work", "/home/test")
    private val failures = mutableListOf<String>()
    private val options = listOf(Opt("ttl", "DURATION", ""), Opt("once", null, ""), Opt("to", "DIR", ""), Opt("max-mb", "N", ""))
    private fun args(vararg argv: String) = Args.parse(argv.toList(), options)

    @Test fun sharesKeepRawPathsDefaultsAndTheSevenDayLimit() {
        val input = FileLinkInput.parseShare(args("../file", "--once"), context, failures::add)
        assertEquals("/file", input.path.getOrThrow().value)
        assertEquals(3600000, input.ttlMs.getOrThrow())
        assertEquals(true, input.isOnce)
        assertEquals(604800000, FileLinkInput.parseShare(args("/file", "--ttl=7d"), context, failures::add).ttlMs.getOrThrow())
        val oversized = FileLinkInput.parseShare(args("/file", "--ttl=8d"), context, failures::add)
        assertEquals("--ttl can be at most 7d", assertFailsWith<CommandFailure> { oversized.ttlMs.getOrThrow() }.message)
    }

    @Test fun missingPathsAndBadDurationsStaySeparateUntilRead() {
        val input = FileLinkInput.parseShare(args("--ttl=bad"), context, failures::add)
        assertEquals("missing path", assertFailsWith<UsageException> { input.path.getOrThrow() }.message)
        assertEquals("'bad' isn't a duration like 30m, 2h or 7d", assertFailsWith<UsageException> { input.ttlMs.getOrThrow() }.message)
        assertEquals(List(2) { "Invalid command arguments" }, failures)
    }

    @Test fun receivesKeepDirectoryAndMegabyteClamps() {
        val input = FileLinkInput.parseReceive(args(), context, failures::add)
        assertEquals("/home/test/inbox", input.directory.getOrThrow().value)
        assertEquals(3600000, input.ttlMs.getOrThrow())
        assertEquals(500000000, input.maxBytes.getOrThrow())
        listOf("0" to 1000000L, "-1" to 1000000L, "4001" to 4000000000L).forEach { (raw, expected) ->
            val parsed = FileLinkInput.parseReceive(args("--to=relative", "--max-mb=$raw"), context, failures::add)
            assertEquals("/work/relative", parsed.directory.getOrThrow().value)
            assertEquals(expected, parsed.maxBytes.getOrThrow())
        }
    }

    @Test fun receivesKeepDurationErrorsBeforeSizeErrorsAndRejectOverflow() {
        val input = FileLinkInput.parseReceive(args("--ttl=8d", "--max-mb=bad"), context, failures::add)
        assertEquals("--ttl can be at most 7d", assertFailsWith<CommandFailure> { input.ttlMs.getOrThrow() }.message)
        assertEquals("--max-mb needs a whole number, got 'bad'", assertFailsWith<UsageException> { input.maxBytes.getOrThrow() }.message)
        for (ttl in listOf("-1s", "9223372036854775807s", "9223372036854775808s", "18446744073709552s")) {
            assertFailsWith<UsageException> { FileLinkInput.parseReceive(args("--ttl=$ttl"), context, failures::add).ttlMs.getOrThrow() }
            assertFailsWith<UsageException> { FileLinkInput.parseShare(args("file", "--ttl=$ttl"), context, failures::add).ttlMs.getOrThrow() }
        }
    }

    @Test fun revocationKeepsAllCaseSensitivityAndPrefixLength() {
        assertIs<FileLinkInput.RevokeTarget.All>(FileLinkInput.parseRevoke(args("all"), failures::add).target.getOrThrow())
        assertEquals("abcdef", assertIs<FileLinkInput.RevokeTarget.Id>(FileLinkInput.parseRevoke(args("abcdef"), failures::add).target.getOrThrow()).prefix)
        val short = FileLinkInput.parseRevoke(args("ALL"), failures::add)
        assertEquals("give at least 6 characters of the id", assertFailsWith<CommandFailure> { short.target.getOrThrow() }.message)
        val missing = FileLinkInput.parseRevoke(args(), failures::add)
        assertEquals("missing link id (from 'receptor files links') or 'all'", assertFailsWith<UsageException> { missing.target.getOrThrow() }.message)
    }
}

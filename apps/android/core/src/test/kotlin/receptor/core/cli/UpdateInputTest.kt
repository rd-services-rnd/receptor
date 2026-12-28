package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UpdateInputTest {
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf(Opt("file", "PATH", ""), Opt("from-stdin", null, "")))
    private fun parse(args: Args) { UpdateInput.parse(args) {}.getOrThrow() }

    @Test fun keepsMissingFileBeforeStdinFlagErrors() {
        for (values in listOf(emptyArray(), arrayOf("--from-stdin"))) {
            assertEquals("--file is required", assertFailsWith<UsageException> { parse(args(*values)) }.message)
        }
        for (text in listOf("", "path.apk")) {
            assertEquals("run it through the receptor command: --file PATH", assertFailsWith<UsageException> { parse(args("--file=$text")) }.message)
        }
    }

    @Test fun keepsEmptyFileNamesAndLastOptionSemantics() {
        parse(args("--file=", "--from-stdin"))
        parse(args("--file=one", "--file=two", "--from-stdin"))
    }
    @Test fun keptFailuresRecordStableEvents() {
        val events = mutableListOf<String>()
        assertEquals(true, UpdateInput.parse(args(), events::add).isFailure)
        assertEquals(true, AuditInput.parse(Args.parse(listOf("--since=private"), listOf(Opt("since", "WHEN", ""))), events::add).isFailure)
        assertEquals(List(2) { "Invalid command arguments" }, events)
    }
}


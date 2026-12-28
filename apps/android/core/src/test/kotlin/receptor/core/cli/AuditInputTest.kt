package receptor.core.cli

import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AuditInputTest {
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf(Opt("since", "WHEN", "")))
    private fun parse(args: Args) = AuditInput.parse(args) {}.getOrThrow()

    @Test fun rejectsEvenEmptySince() {
        parse(args())
        for (text in listOf("", "0", "2h", "bad")) {
            val failure = assertFailsWith<CommandFailure> { parse(args("--since=$text")) }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals("--since isn't supported here yet; use --limit", failure.message)
        }
    }
}

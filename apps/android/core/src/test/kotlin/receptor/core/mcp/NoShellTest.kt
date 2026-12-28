package receptor.core.mcp

import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals

class NoShellTest {
    @Test fun aRefusalNamesWhatWasRefusedUnderTheNoShellReason() {
        val failure = NoShell.buildRefusal("`|`")
        assertEquals(listOf<Any?>(Exit.DENIED, "no-shell", "`|` can't be used here."), listOf(failure.code, failure.reason, failure.message))
    }

    @Test fun theRefusalTextIsWhatTheAgentReads() {
        assertEquals(
            "receptor: no-shell: `|` can't be used here.\n" +
                "hint: This phone has no shell. Each exec runs one receptor command, with plain or quoted words.\n",
            NoShell.buildRefusalText("`|`"),
        )
    }
}

package receptor.core.screen

import receptor.core.Exit
import receptor.core.cli.CommandFailure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ActTargetTest {
    @Test fun `an act whose target app can't be read is retried later, never admitted against nothing`() {
        val failure = assertFailsWith<CommandFailure> { ActTarget.requireKnownPackage(null) }
        assertEquals(Exit.RETRY_LATER, failure.code)
        assertEquals(null, failure.reason)
    }

    @Test fun `a known target app passes through`() {
        assertEquals("com.example.browser", ActTarget.requireKnownPackage("com.example.browser"))
    }
}

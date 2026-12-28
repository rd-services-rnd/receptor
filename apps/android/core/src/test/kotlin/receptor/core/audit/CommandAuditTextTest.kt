package receptor.core.audit

import kotlin.test.Test
import kotlin.test.assertEquals

class CommandAuditTextTest {
    @Test fun `a command that failed records what it tried, never what it would have done`() {
        val text = CommandAuditText.build(done = "Tapped a point in Browser", isFailure = true) { "tap a point in Browser" }
        assertEquals(null, text.done)
        assertEquals("tap a point in Browser", text.verb)
    }

    @Test fun `a command that worked records what it did`() {
        val text = CommandAuditText.build(done = "Tapped a point in Browser", isFailure = false) { error("not asked") }
        assertEquals("Tapped a point in Browser", text.done)
        assertEquals(null, text.verb)
    }
}

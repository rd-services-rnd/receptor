package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PausedTextTest {
    @Test fun `a per-agent pause refusal names the paused agent`() {
        assertEquals("the owner paused Test Agent 1 on the phone.", PausedText.buildAgentPaused("the owner", "Test Agent 1"))
        assertEquals("Test Agent 1", PausedText.findPausedAgent("the owner paused Test Agent 1 on the phone."))
        assertEquals("Test Agent 1", PausedText.findPausedAgent("The owner paused Test Agent 1 on the phone."))
        assertEquals("Claude", PausedText.findPausedAgent("Sam paused Claude on the phone."))
    }

    @Test fun `a global Receptor pause or unrecognised message has no paused agent name`() {
        assertEquals("the owner paused Receptor on the phone.", PausedText.buildReceptorPaused("the owner"))
        assertNull(PausedText.findPausedAgent("the owner paused Receptor on the phone."))
        assertNull(PausedText.findPausedAgent("Sam paused Receptor on the phone."))
        assertNull(PausedText.findPausedAgent("Paused."))
        assertNull(PausedText.findPausedAgent(" paused Test Agent 1 on the phone."))
        assertNull(PausedText.findPausedAgent(null))
    }
}

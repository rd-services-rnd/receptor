package app.receptor.broker.approval

import receptor.core.cli.screen.ScreenDescriptionInput
import receptor.core.policy.Redact
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MessagingActDetailsTest {

    @Test fun `the tapped element reads its text before its description`() {
        assertEquals("Send", MessagingActDetails.findElement("Send", "Send message"))
        assertEquals("Send message", MessagingActDetails.findElement(" ", "Send message"))
        assertNull(MessagingActDetails.findElement(null, ""))
    }

    @Test fun `the tapped element hides codes and is cut to the target length`() {
        assertEquals("Your code is ${Redact.MARK}", MessagingActDetails.findElement("Your code is 123456", null))
        assertEquals(ScreenDescriptionInput.MAX_TARGET_TEXT, MessagingActDetails.findElement("a".repeat(200), null)?.length)
    }
}

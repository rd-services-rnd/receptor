package app.receptor.broker.approval

import app.receptor.broker.approval.Approvals
import app.receptor.broker.StringsXml
import receptor.core.cli.Description
import receptor.core.policy.RequestStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FingerprintDetailTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private fun request(description: Description?, steps: List<RequestStep> = emptyList()) = Approvals.Request(
        "r1", Approvals.Kind.OUTBOUND, "c1", "Claude", "Claude wants to leave a trigger that sends events out", null, description, "receptor trigger add", null, null, 1_000L,
        steps = steps,
    )

    @Test fun `the prompt adds only where it goes, not the action the title already names`() {
        val trigger = Description("Leave a trigger that sends events out", listOf("When" to "a text arrives", "To" to "example.com"))
        assertEquals("To example.com", findFingerprintDetail(request(trigger), ::text))
    }

    @Test fun `a message shows who it goes to and its first line`() {
        val text = Description("Send a text", listOf("To" to "Alex Example", "Message" to "On my way\nsee you soon"))
        assertEquals("To Alex Example: On my way", findFingerprintDetail(request(text), ::text))
    }

    @Test fun `an action with no detail beyond its title adds nothing`() {
        assertNull(findFingerprintDetail(request(Description("Turn on the torch")), ::text))
        assertNull(findFingerprintDetail(request(null), ::text))
    }

    @Test fun `a request with steps leaves them to the screen`() {
        val step = RequestStep(1, Description("Send a text", listOf("To" to "Alex Example")), "receptor sms send")
        assertNull(findFingerprintDetail(request(null, steps = listOf(step, step)), ::text))
    }

    @Test fun `another detail shows its value without the title`() {
        val delete = Description("Delete from Health Connect", listOf("Kind" to "body fat", "Entries" to "2"))
        assertEquals("body fat", findFingerprintDetail(request(delete), ::text))
    }
}

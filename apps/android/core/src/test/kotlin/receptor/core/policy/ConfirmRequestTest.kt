package receptor.core.policy

import receptor.core.changes.ItemChangeKind
import receptor.core.cli.Description
import receptor.core.cli.Tier
import kotlin.test.Test
import kotlin.test.assertEquals

class ConfirmRequestTest {
    private val add = Description("Add a contact", change = ItemChangeKind.ADD)
    private val delete = Description("Delete a contact", change = ItemChangeKind.DELETE)

    private val sendText = Description("Send a text")

    private fun warning(kind: RequestKind, vararg steps: Description?): RequestWarning? {
        val single = steps.singleOrNull()
        return ConfirmRequest("c", "Agent", Tier.OUTBOUND, "", null, kind, single, steps = if (steps.size == 1) emptyList() else steps.mapIndexed { i, step -> RequestStep(i + 1, step, "") }).warning
    }

    @Test fun `a change on the phone warns only when it can't be undone`() {
        for (kind in listOf(RequestKind.OUTBOUND, RequestKind.ALWAYS, RequestKind.STEP)) {
            assertEquals(null, warning(kind, add))
            assertEquals(null, warning(kind, add, add))
            assertEquals(RequestWarning.IRREVERSIBLE, warning(kind, delete))
            assertEquals(RequestWarning.IRREVERSIBLE, warning(kind, add, delete))
            assertEquals(RequestWarning.IRREVERSIBLE, warning(kind, sendText, delete))
        }
    }

    @Test fun `a request that sends something warns that it leaves the phone`() {
        for (kind in listOf(RequestKind.OUTBOUND, RequestKind.MESSAGING_ACT)) {
            assertEquals(RequestWarning.LEAVES_PHONE, warning(kind, sendText))
            assertEquals(RequestWarning.LEAVES_PHONE, warning(kind, null))
        }
        assertEquals(RequestWarning.LEAVES_PHONE, warning(RequestKind.OUTBOUND, sendText, add))
    }

    @Test fun `an act that always asks warns that it can't be undone and a step warns of nothing`() {
        assertEquals(RequestWarning.IRREVERSIBLE, warning(RequestKind.ALWAYS, null))
        assertEquals(RequestWarning.IRREVERSIBLE, warning(RequestKind.ALWAYS, add, null))
        assertEquals(null, warning(RequestKind.STEP, null))
        assertEquals(null, warning(RequestKind.STEP, sendText))
    }
}

package app.receptor.broker.approval

import receptor.core.cli.Description
import receptor.core.policy.RequestStep
import kotlin.test.Test
import kotlin.test.assertEquals

class PublicTitleTest {
    private fun hasPrivateTitle(kind: Approvals.Kind, steps: List<RequestStep> = emptyList()) =
        Approvals.Request("r1", kind, "c1", "Claude", "Claude wants to act", null, null, "", null, null, 1_000L, steps = steps).hasPrivateTitle

    @Test fun aTitleThatMayNameSomeoneStaysOffTheLockScreen() {
        assertEquals(
            listOf(Approvals.Kind.STEP, Approvals.Kind.MESSAGING_ACT),
            Approvals.Kind.entries.filter { hasPrivateTitle(it) },
        )
    }

    @Test fun aBatchTitleNamesItsRecipientsSoItStaysOffTheLockScreen() {
        val steps = listOf(RequestStep(1, null, "receptor sms send Sam Hi"))
        assertEquals(true, hasPrivateTitle(Approvals.Kind.OUTBOUND, steps))
        assertEquals(true, hasPrivateTitle(Approvals.Kind.ALWAYS, steps))
    }
}

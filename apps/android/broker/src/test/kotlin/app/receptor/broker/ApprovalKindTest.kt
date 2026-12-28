package app.receptor.broker

import app.receptor.broker.approval.Approvals
import kotlin.test.Test
import kotlin.test.assertEquals

class ApprovalKindTest {
    @Test fun onlySignInStaysOffTheLockScreen() {
        assertEquals(
            listOf(Approvals.Kind.SIGN_IN),
            Approvals.Kind.entries.filterNot { it.opensOverLockScreen },
        )
    }

    @Test fun onlyTheAppAllowanceTitleLeavesOutWhoAsked() {
        assertEquals(
            listOf(Approvals.Kind.WORK_IN_APP),
            Approvals.Kind.entries.filterNot { it.hasAgentInTitle },
        )
    }
}

package receptor.core.sandbox

import receptor.core.sandbox.SandboxPreparationPlan.AccessDecision
import receptor.core.sandbox.SandboxPreparationPlan.MoveDecision
import kotlin.test.Test
import kotlin.test.assertEquals

class SandboxPreparationPlanTest {
    private val active = SandboxAssignment(SandboxSlot.OFFLINE1, 10001, "active-id")
    private val installed = mapOf(
        SandboxSlot.OFFLINE1 to 10001,
        SandboxSlot.ONLINE1 to 10002,
        SandboxSlot.OFFLINE2 to 10003,
        SandboxSlot.ONLINE2 to 10004,
    )

    @Test fun decidesAccessFromTrackingUidAndPreparedMarker() {
        assertEquals(
            AccessDecision.RefuseUntracked,
            SandboxPreparationPlan.decideAccess(isTracked = false, active, active.uid, active.id),
        )
        assertEquals(
            AccessDecision.RefuseUidMismatch,
            SandboxPreparationPlan.decideAccess(isTracked = true, active, installedUid = null, active.id),
        )
        assertEquals(
            AccessDecision.RefuseUidMismatch,
            SandboxPreparationPlan.decideAccess(isTracked = true, active, installedUid = 99999, active.id),
        )
        assertEquals(
            AccessDecision.Ready,
            SandboxPreparationPlan.decideAccess(isTracked = true, active, active.uid, active.id),
        )
        assertEquals(
            AccessDecision.WipeAndPrepare,
            SandboxPreparationPlan.decideAccess(isTracked = true, active, active.uid, preparedId = null),
        )
        assertEquals(
            AccessDecision.WipeAndPrepare,
            SandboxPreparationPlan.decideAccess(isTracked = true, active, active.uid, preparedId = "other-id"),
        )
    }

    @Test fun decidesHomeMoveCopyFromTrackingUidsAndSourceMarker() {
        val target = SandboxAssignment(SandboxSlot.ONLINE2, 10004, "moved-id")
        assertEquals(
            MoveDecision.RefuseUntracked,
            SandboxPreparationPlan.decideMove(isTracked = false, active, target, installed, active.id),
        )
        assertEquals(
            MoveDecision.RefuseUidMismatch,
            SandboxPreparationPlan.decideMove(isTracked = true, active, target, installed - active.slot, active.id),
        )
        assertEquals(
            MoveDecision.RefuseUidMismatch,
            SandboxPreparationPlan.decideMove(isTracked = true, active, target, installed + (target.slot to 19999), active.id),
        )
        assertEquals(
            MoveDecision.Proceed(copyFromSource = true),
            SandboxPreparationPlan.decideMove(isTracked = true, active, target, installed, active.id),
        )
        assertEquals(
            MoveDecision.Proceed(copyFromSource = false),
            SandboxPreparationPlan.decideMove(isTracked = true, active, target, installed, fromPreparedId = "other"),
        )
        assertEquals(
            MoveDecision.Proceed(copyFromSource = false),
            SandboxPreparationPlan.decideMove(isTracked = true, active, target, installed, fromPreparedId = null),
        )
    }
}

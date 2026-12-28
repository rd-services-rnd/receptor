package app.receptor.broker

import app.receptor.broker.agents.AgentWrite
import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.sandbox.SandboxSetups
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SandboxSetupsTest : SandboxSetupsHarness() {
    @Test fun anErrorWhileSavingStopsTheSetupWithoutAssigningTheSlotAndReleasesIt() {
        installed[SandboxSlot.OFFLINE1] = 10001
        val plan = assignments.getPlan("first", CodeAccess.OFFLINE) as SandboxPlan.Ready
        setups.start("first", plan, AgentWrite({ error("the database failed") }) { events += "save" })
        assertEquals(SandboxSetups.Progress.Failed(SandboxSetups.Failure.STOPPED), setups.findProgress("first"))
        assertEquals(CodeAccess.NONE, modes["first"])
        assertNull(store.find("first"))
        assertEquals(plan, assignments.getPlan("first", CodeAccess.OFFLINE))
        assertEquals(SandboxPlan.Reuse(SandboxSlot.OFFLINE1, filesFrom = null), assignments.getPlan("second", CodeAccess.OFFLINE))
    }

    @Test fun startingASetupForASlotClaimedByAnotherAgentFailsWithNoSlot() {
        installed[SandboxSlot.OFFLINE1] = 10001
        val plan = assignments.getPlan("first", CodeAccess.OFFLINE) as SandboxPlan.Ready
        modes["second"] = CodeAccess.OFFLINE
        val second = requireNotNull(assignments.findOrAssign("second"))
        assertFalse(setups.start("first", plan, buildFirstWrite(CodeAccess.OFFLINE)))
        assertNull(store.find("first"))
        assertEquals(CodeAccess.NONE, modes["first"])
        assertEquals(second, store.find("second"))
        assertEquals(SandboxSetups.Progress.Failed(SandboxSetups.Failure.NO_SLOT), setups.findProgress("first"))
    }

    @Test fun anInstalledSlotIsNotDownloadedAgain() {
        installed[SandboxSlot.OFFLINE1] = 10001
        startTrusted()
        assertEquals(listOf("save"), events)
        assertEquals(SandboxSlot.OFFLINE1, store.find("first")?.slot)
    }

    @Test fun turningOnInternetMovesTheFilesBeforeTheModeChanges() {
        installed[SandboxSlot.ONLINE1] = 10002
        installed[SandboxSlot.OFFLINE1] = 10001
        startTrusted()
        events.clear()
        val plan = assignments.getPlan("first", CodeAccess.ONLINE) as SandboxPlan.Ready
        setups.start("first", plan, buildFirstWrite(CodeAccess.ONLINE))
        assertEquals(listOf("move offline1 to online1", "save"), events)
        assertEquals(SandboxSlot.ONLINE1, store.find("first")?.slot)
        assertEquals(SandboxSlot.OFFLINE1, store.findStop(SandboxSlot.OFFLINE1)?.slot)
    }

    @Test fun aFailedMoveKeepsTheAgentOnItsOldSandbox() {
        installed[SandboxSlot.OFFLINE1] = 10001
        installed[SandboxSlot.ONLINE1] = 10002
        startTrusted()
        val before = store.find("first")
        movesFiles = false
        setups.start("first", assignments.getPlan("first", CodeAccess.ONLINE) as SandboxPlan.Ready, buildFirstWrite(CodeAccess.ONLINE))
        assertEquals(CodeAccess.OFFLINE, modes["first"])
        assertEquals(before, store.find("first"))
        assertEquals(SandboxSetups.Progress.Failed(SandboxSetups.Failure.MOVE), setups.findProgress("first"))
        assertEquals(SandboxPlan.Reuse(SandboxSlot.ONLINE1, filesFrom = SandboxSlot.OFFLINE1), assignments.getPlan("first", CodeAccess.ONLINE))
    }

    @Test fun homeMoveRequiresTheSourcesOwnerToHoldTheDestinationReservation() {
        installed[SandboxSlot.OFFLINE1] = 10001
        installed[SandboxSlot.ONLINE1] = 10002
        startTrusted()
        val source = requireNotNull(store.find("first"))
        val target = requireNotNull(assignments.buildTarget("first", SandboxSlot.ONLINE1))
        modes["second"] = CodeAccess.NONE

        assertFalse(assignments.canMoveHome(source, target))
        assertTrue(assignments.reserve("second", target.slot))
        assertFalse(assignments.reserve("first", target.slot))
        assertFalse(assignments.canMoveHome(source, target))
        assignments.release("first", target.slot)
        assertFalse(assignments.reserve("first", target.slot))
        assignments.release("second", target.slot)

        assertTrue(assignments.reserve("first", target.slot))
        assertTrue(assignments.canMoveHome(source, target))
        assertFalse(assignments.canMoveHome(source, target.copy(uid = 10003)))
        assignments.release("first", target.slot)
        assertEquals(SandboxAssignments.SwitchOutcome.SLOT_TAKEN, assignments.switchMovedHome("first", source, target) { error("unexpected assignment change") })
        assertEquals(source, store.find("first"))
    }

    @Test fun aSetupWhoseSaveIsRefusedAssignsNothingAndShowsAgentChangedFailure() {
        installed[SandboxSlot.OFFLINE1] = 10001
        val plan = assignments.getPlan("first", CodeAccess.OFFLINE) as SandboxPlan.Ready
        assertTrue(setups.start("first", plan, buildFirstWrite(CodeAccess.OFFLINE, isSaved = false)))
        assertEquals(CodeAccess.NONE, modes["first"])
        assertNull(store.find("first"))
        assertEquals(SandboxSetups.Progress.Failed(SandboxSetups.Failure.AGENT_CHANGED), setups.findProgress("first"))
        assertFalse(setups.canRetry("first"))
        assertEquals(listOf("failure"), events)
        assertEquals(SandboxPlan.Reuse(SandboxSlot.OFFLINE1, filesFrom = null), assignments.getPlan("second", CodeAccess.OFFLINE))
    }

    @Test fun aMissingSlotLeavesTheModeAloneUntilTheOwnerInstallsItAndRetries() {
        setups.showNoSlot("first", CodeAccess.OFFLINE, buildFirstWrite(CodeAccess.OFFLINE))
        assertFalse(setups.retry("first"))
        assertEquals(CodeAccess.NONE, modes["first"])
        assertNull(store.find("first"))
        installed[SandboxSlot.OFFLINE2] = 10002
        assertTrue(setups.retry("first"))
        assertEquals(SandboxSlot.OFFLINE2, store.find("first")?.slot)
        assertEquals(CodeAccess.OFFLINE, modes["first"])
    }
}

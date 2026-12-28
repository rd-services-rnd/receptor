package app.receptor.broker

import app.receptor.broker.agents.AgentWrite
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.sandbox.SandboxLeaving
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SandboxKeepingTest {
    private val modes = linkedMapOf("first" to CodeAccess.NONE, "second" to CodeAccess.NONE)
    private val installed = mutableMapOf(SandboxSlot.OFFLINE1 to 10001, SandboxSlot.ONLINE1 to 10002)
    private val store = MemorySandboxStore()
    private val stops = linkedMapOf<SandboxAssignment, (Boolean) -> Unit>()
    private var nextId = 0
    private val assignments = SandboxAssignments({ modes.toMap() }, store, { installed.toMap() },
        { (++nextId).toString() }, { sandbox, finish -> stops[sandbox] = finish }, {})
    private val deleted = mutableListOf<Pair<String, SandboxSlot>>()
    private val leaving = SandboxLeaving(assignments) { connectionId, slot -> deleted += connectionId to slot }

    private fun buildFirstWrite(code: CodeAccess) = AgentWrite({ modes["first"] = code; true }) {}

    private fun moveFirstToOffline(): SandboxAssignment {
        modes["first"] = CodeAccess.OFFLINE
        return requireNotNull(assignments.findOrAssign("first"))
    }

    private fun removeFirst() {
        assertTrue(leaving.remove("first") { assignments.retireAllThen("first") { modes.remove("first") }; true })
        assignments.requestPendingStops()
    }

    @Test fun movingDownWithKeepFilesStopsTheSandboxAndKeepsTheSlotForTheAgent() {
        val first = moveFirstToOffline()
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))
        assertNull(store.find("first"))
        assertEquals(first, store.findKept("first"))
        assertEquals(listOf(first), stops.keys.toList())
        stops.getValue(first)(true)
        modes["second"] = CodeAccess.OFFLINE
        assertNull(assignments.findOrAssign("second"))
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), assignments.getPlan("second", CodeAccess.OFFLINE))
        assertEquals(emptyList(), deleted)
    }

    @Test fun movingBackUpReusesTheKeptSlotWithTheSameIdSoNothingIsWiped() {
        val first = moveFirstToOffline()
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))
        val plan = assignments.getPlan("first", CodeAccess.OFFLINE)
        assertEquals(SandboxPlan.Reuse(SandboxSlot.OFFLINE1, filesFrom = null), plan)
        val target = requireNotNull(assignments.buildTarget("first", SandboxSlot.OFFLINE1))
        assertEquals(first, target)
        assignments.switchTo("first", target, buildFirstWrite(CodeAccess.OFFLINE).saveIfUnchanged)
        assertEquals(first, store.find("first"))
        assertNull(store.findKept("first"))
        assertNull(store.findStop(SandboxSlot.OFFLINE1))
    }

    @Test fun cancellingRemovalInAppInfoKeepsTheAssignmentAndFiles() {
        val first = moveFirstToOffline()
        leaving.leave("first", keepsFiles = false, AgentWrite({ modes["first"] = CodeAccess.NONE; true }) { assignments.applyModes() })
        assertNull(store.find("first"))
        assertEquals(first, store.findKept("first"))
        assertEquals(first, store.findStop(SandboxSlot.OFFLINE1))
        assertEquals(listOf("first" to SandboxSlot.OFFLINE1), deleted)
    }

    @Test fun removingAnAgentOffersAppInfoOnlyAfterDisconnect() {
        moveFirstToOffline()
        assertEquals(false, leaving.remove("first") { false })
        assertEquals(emptyList(), deleted)
        assertTrue(leaving.remove("first") { true })
        assertEquals(listOf("first" to SandboxSlot.OFFLINE1), deleted)
    }

    @Test fun aRemovedAgentsSlotIsNotGivenToAnotherAgentWhileItsUninstallIsWaiting() {
        val first = moveFirstToOffline()
        removeFirst()
        stops.getValue(first)(true)
        modes["second"] = CodeAccess.OFFLINE
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), assignments.getPlan("second", CodeAccess.OFFLINE))
        assertFalse(assignments.reserve("second", first.slot))
        assertNull(assignments.findOrAssign("second"))
    }

    @Test fun anUninstallThatEndsWithTheSandboxStillInstalledFreesItsSlot() {
        val first = moveFirstToOffline()
        removeFirst()
        stops.getValue(first)(true)
        assignments.endAppInfoVisits()
        modes["second"] = CodeAccess.OFFLINE
        assertEquals(SandboxPlan.Reuse(first.slot, filesFrom = null), assignments.getPlan("second", CodeAccess.OFFLINE))
        assertEquals(first.slot, assignments.findOrAssign("second")?.slot)
    }

    @Test fun aSlotReinstalledAfterItsUninstallIsFreeEvenWithoutTheRemovalBroadcast() {
        val first = moveFirstToOffline()
        removeFirst()
        stops.getValue(first)(true)
        installed[first.slot] = 10005
        modes["second"] = CodeAccess.OFFLINE
        assertEquals(SandboxAssignment(first.slot, 10005, "2"), assignments.findOrAssign("second"))
    }

    @Test fun aSlotWhoseUninstallRemovedItIsFreeToInstallAgain() {
        val first = moveFirstToOffline()
        removeFirst()
        installed.remove(first.slot)
        assignments.onRemoved(first.slot, first.uid)
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), assignments.getPlan("second", CodeAccess.OFFLINE))
    }

    @Test fun removingAnAgentWithAKeptSandboxUninstallsTheKeptSlot() {
        moveFirstToOffline()
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))
        leaving.remove("first") { true }
        assertEquals(listOf("first" to SandboxSlot.OFFLINE1), deleted)
    }

    @Test fun anInternetMoveCopiesFromTheOldSlotAndRetiresIt() {
        val first = moveFirstToOffline()
        val plan = assignments.getPlan("first", CodeAccess.ONLINE)
        assertEquals(SandboxPlan.Reuse(SandboxSlot.ONLINE1, filesFrom = SandboxSlot.OFFLINE1), plan)
        val target = requireNotNull(assignments.buildTarget("first", SandboxSlot.ONLINE1))
        assignments.switchTo("first", target, buildFirstWrite(CodeAccess.ONLINE).saveIfUnchanged)
        assertEquals(target, store.find("first"))
        assertEquals(first, store.findStop(SandboxSlot.OFFLINE1))
    }

    @Test fun aReservedSlotIsNotGivenToAnotherAgent() {
        assertTrue(assignments.reserve("first", SandboxSlot.OFFLINE1))
        modes["second"] = CodeAccess.OFFLINE
        assertNull(assignments.findOrAssign("second"))
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), assignments.getPlan("second", CodeAccess.OFFLINE))
        assignments.release("first", SandboxSlot.OFFLINE1)
        assertEquals(SandboxSlot.OFFLINE1, assignments.findOrAssign("second")?.slot)
    }

    @Test fun movingBackUpWhileTheKeptSlotIsStillStoppingReservesAndRestoresIt() {
        val first = moveFirstToOffline()
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))
        assertEquals(first, store.findStop(SandboxSlot.OFFLINE1))
        assertTrue(assignments.reserve("first", SandboxSlot.OFFLINE1))
        modes["second"] = CodeAccess.NONE
        assertFalse(assignments.reserve("second", SandboxSlot.OFFLINE1))
        val target = requireNotNull(assignments.buildTarget("first", SandboxSlot.OFFLINE1))
        assertEquals(SandboxAssignments.SwitchOutcome.SWITCHED, assignments.switchTo("first", target, buildFirstWrite(CodeAccess.OFFLINE).saveIfUnchanged))
        assertEquals(first, store.find("first"))
        assertNull(store.findStop(SandboxSlot.OFFLINE1))
    }

    @Test fun removingAKeptSlotsPackageFreesIt() {
        val first = moveFirstToOffline()
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))
        assignments.onRemoved(first.slot, first.uid)
        assertNull(store.findKept("first"))
        assertNull(store.findStop(first.slot))
    }

    @Test fun aRemovedKeptPackageIsForgottenWithoutQueueingAStopForIt() {
        val first = moveFirstToOffline()
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))
        val neverRetiresKept = object : SandboxAssignments.Store by store {
            override fun retireKept(connectionId: String, assignment: SandboxAssignment) = error("a removed package has nothing left to stop")
        }
        SandboxAssignments({ modes.toMap() }, neverRetiresKept, { installed.toMap() }, { "unused" }, { _, _ -> }, {}).onRemoved(first.slot, first.uid)
        assertNull(store.findKept("first"))
        assertNull(store.findStop(first.slot))
    }

    @Test fun openingAppInfoKeepsTheSlotUntilAndroidConfirmsRemoval() {
        val first = moveFirstToOffline()
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))
        stops.getValue(first)(true)
        leaving.deleteKept("first")
        assertEquals(first, store.findKept("first"))
        assertNull(store.findStop(SandboxSlot.OFFLINE1))
        assertEquals(listOf("first" to SandboxSlot.OFFLINE1), deleted)
    }

    @Test fun deletingWithNothingKeptDoesNothing() {
        leaving.deleteKept("first")
        assertEquals(emptyList(), deleted)
        assertNull(store.find("first"))
        assertNull(store.findKept("first"))
        assertNull(store.findStop(SandboxSlot.OFFLINE1))
    }

    @Test fun aDeletedKeptSlotIsFreeOnceItsPackageIsGone() {
        val first = moveFirstToOffline()
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))
        stops.getValue(first)(true)
        leaving.deleteKept("first")
        installed.remove(first.slot)
        assignments.onRemoved(first.slot, first.uid)
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), assignments.getPlan("second", CodeAccess.OFFLINE))
    }

    @Test fun disconnectingAllAgentsCancelsSetupsAndRetiresEveryAssignedOrKeptSandbox() {
        val first = moveFirstToOffline()
        modes["second"] = CodeAccess.ONLINE
        val second = requireNotNull(assignments.findOrAssign("second"))
        leaving.leave("first", keepsFiles = true, buildFirstWrite(CodeAccess.NONE))

        val cancelled = mutableListOf<String>()
        val disconnected = mutableListOf<String>()
        OwnerPermissions.disconnectAllAgents(listOf("first", "second", "third"), cancelled::add) { id ->
            disconnected += id
            assignments.retireAllThen(id) { modes.remove(id) }
        }

        assertEquals(listOf("first", "second", "third"), cancelled)
        assertEquals(listOf("first", "second", "third"), disconnected)
        assertEquals(emptyList(), deleted)
        assertNull(store.findKept("first"))
        assertNull(store.find("second"))
        assertEquals(first, store.findStop(first.slot))
        assertEquals(second, store.findStop(second.slot))
        assignments.requestPendingStops()
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), assignments.getPlan("third", CodeAccess.OFFLINE))
        stops.getValue(first)(true)
        stops.getValue(second)(true)
        assertEquals(SandboxPlan.Reuse(first.slot, filesFrom = null), assignments.getPlan("third", CodeAccess.OFFLINE))
    }
}

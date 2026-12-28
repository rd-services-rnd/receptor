package app.receptor.broker

import app.receptor.broker.sandbox.SandboxAssignments
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class SandboxAssignmentsTest {
    private val modes = linkedMapOf("first" to CodeAccess.NONE, "second" to CodeAccess.NONE)
    private val installed = mutableMapOf(SandboxSlot.OFFLINE1 to 10001, SandboxSlot.ONLINE1 to 10002)
    private val store = MemorySandboxStore()
    private val stops = linkedMapOf<SandboxAssignment, (Boolean) -> Unit>()
    private var nextId = 0
    private var changes = 0
    private val assignments = SandboxAssignments({ modes.toMap() }, store, { installed.toMap() },
        { (++nextId).toString() }, { sandbox, finish -> stops[sandbox] = finish }, {}, { changes++ })

    @Test fun movingToCodeAssignsAnInstalledSlotAndKeepsItWhileTheKindMatches() {
        assertNull(assignments.findOrAssign("first"))
        modes["first"] = CodeAccess.OFFLINE
        assignments.applyModes()
        val first = store.find("first")
        assertEquals(SandboxAssignment(SandboxSlot.OFFLINE1, 10001, "1"), first)
        assignments.applyModes()
        assertEquals(first, store.find("first"))
    }

    @Test fun movingToNoCodeFreesTheSlotOnlyAfterTheStopIsAcknowledged() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        modes["first"] = CodeAccess.NONE
        modes["second"] = CodeAccess.OFFLINE
        assignments.applyModes()
        assertNull(store.find("first"))
        assertNull(assignments.findOrAssign("second"))
        stops.getValue(first)(true)
        val second = requireNotNull(assignments.findOrAssign("second"))
        assertEquals(first.slot, second.slot)
        assertNotEquals(first.id, second.id)
    }

    @Test fun aKindChangeReservesTheOldSlotAndAssignsOneOfTheNewKind() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        modes["first"] = CodeAccess.ONLINE
        assignments.applyModes()
        val next = requireNotNull(store.find("first"))
        assertEquals(SandboxSlot.ONLINE1, next.slot)
        assertNotEquals(first.id, next.id)
        assertEquals(listOf(first), stops.keys.toList())
    }

    @Test fun disconnectRetiresTheAssignmentAndKeepsTheSlotReservedAcrossAStopFailure() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        store.retire("first", first)
        modes.remove("first")
        modes["second"] = CodeAccess.OFFLINE
        assignments.requestPendingStops()
        stops.getValue(first)(false)
        assertNull(assignments.findOrAssign("second"))
        stops.getValue(first)(true)
        assertEquals(first.slot, assignments.findOrAssign("second")?.slot)
    }

    @Test fun `a late egress report keeps its owner after revocation and slot reuse`() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        assignments.retireAllThen("first") { modes.remove("first") }
        assignments.requestPendingStops()
        stops.getValue(first)(true)
        modes["second"] = CodeAccess.OFFLINE
        val second = requireNotNull(assignments.findOrAssign("second"))

        assertEquals(first.slot, second.slot)
        assertEquals("first", assignments.findAuditOwner(first.slot, first.id, listOf("second")))
        assertEquals("second", assignments.findAuditOwner(second.slot, second.id, listOf("second")))
        assertNull(assignments.findAuditOwner(SandboxSlot.ONLINE1, first.id, listOf("second")))
    }

    @Test fun removingTheAssignedPackageDropsItsAssignmentAndAllowsAnotherUidToTakeIt() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        assignments.onRemoved(first.slot, first.uid)
        assertNull(store.find("first"))
        installed[first.slot] = 10003
        val reinstalled = requireNotNull(assignments.findOrAssign("first"))
        assertEquals(10003, reinstalled.uid)
        assertNotEquals(first.id, reinstalled.id)
    }

    @Test fun switchToRefusesASlotAnotherAgentWasGivenAfterTheReservationEnded() {
        assertTrue(assignments.reserve("first", SandboxSlot.OFFLINE1))
        val target = requireNotNull(assignments.buildTarget("first", SandboxSlot.OFFLINE1))
        assignments.release("first", SandboxSlot.OFFLINE1)
        modes["second"] = CodeAccess.OFFLINE
        val second = requireNotNull(assignments.findOrAssign("second"))
        val outcome = assignments.switchTo("first", target) { error("the mode must not be saved") }
        assertEquals(SandboxAssignments.SwitchOutcome.SLOT_TAKEN, outcome)
        assertNull(store.find("first"))
        assertEquals(second, store.find("second"))
    }

    @Test fun switchToRefusesASlotAnotherAgentReserved() {
        assertTrue(assignments.reserve("second", SandboxSlot.OFFLINE1))
        val target = requireNotNull(assignments.buildTarget("first", SandboxSlot.OFFLINE1))
        assertEquals(SandboxAssignments.SwitchOutcome.SLOT_TAKEN, assignments.switchTo("first", target) { error("the mode must not be saved") })
        assertNull(store.find("first"))
    }

    @Test fun switchToAssignsNothingWhenTheModeIsNotSaved() {
        val target = requireNotNull(assignments.buildTarget("first", SandboxSlot.OFFLINE1))
        assertEquals(SandboxAssignments.SwitchOutcome.NOT_SAVED, assignments.switchTo("first", target) { false })
        assertNull(store.find("first"))
    }

    @Test fun switchToRollsBackTheSlotAndTheRetiredHomeWhenSavingTheModeFails() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        val target = requireNotNull(assignments.buildTarget("first", SandboxSlot.ONLINE1))
        assertFailsWith<IllegalStateException> { assignments.switchTo("first", target) { error("the database failed") } }
        assertEquals(first, store.find("first"))
        assertNull(store.findStop(SandboxSlot.OFFLINE1))
        assertEquals(emptyList(), stops.keys.toList())
    }

    @Test fun keepThenKeepsNothingWhenTheModeIsNotSaved() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        assertFalse(assignments.keepThen("first") { false })
        assertEquals(first, store.find("first"))
        assertNull(store.findKept("first"))
    }

    @Test fun keepThenRollsBackTheKeptHomeWhenSavingTheModeFails() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        assertFailsWith<IllegalStateException> { assignments.keepThen("first") { error("the database failed") } }
        assertEquals(first, store.find("first"))
        assertNull(store.findKept("first"))
        assertNull(store.findStop(SandboxSlot.OFFLINE1))
    }

    @Test fun deletingAConnectionRetiresItsAssignedAndKeptHomesInTheSameStep() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        val kept = SandboxAssignment(SandboxSlot.ONLINE1, 10002, "kept")
        store.keep("first", kept)
        store.deleteStop(SandboxSlot.ONLINE1)
        store.save("first", first)
        assertFailsWith<IllegalStateException> { assignments.retireAllThen("first") { error("the database failed") } }
        assertEquals(first, store.find("first"))
        assertEquals(kept, store.findKept("first"))
        assertEquals("deleted", assignments.retireAllThen("first") { "deleted" })
        assertNull(store.find("first"))
        assertNull(store.findKept("first"))
        assertEquals(first, store.findStop(SandboxSlot.OFFLINE1))
        assertEquals(kept, store.findStop(SandboxSlot.ONLINE1))
    }

    @Test fun deletingAConnectionWaitsForApplyModesToFinish() {
        val listing = CountDownLatch(1)
        val finishListing = CountDownLatch(1)
        val order = Collections.synchronizedList(mutableListOf<String>())
        val blocking = SandboxAssignments({
            listing.countDown()
            finishListing.await()
            order += "listed under the lock"
            mapOf("first" to CodeAccess.OFFLINE)
        }, store, { installed.toMap() }, { (++nextId).toString() }, { _, _ -> }, {})
        val applying = thread { blocking.applyModes() }
        listing.await()
        val deleting = thread { blocking.retireAllThen("first") { order += "deleted" } }
        deleting.join(SETTLE_MS)
        assertTrue(deleting.isAlive)
        finishListing.countDown()
        applying.join()
        deleting.join()
        assertEquals(listOf("listed under the lock", "deleted"), order.toList())
        assertNull(store.find("first"))
        assertEquals(SandboxSlot.OFFLINE1, store.findStop(SandboxSlot.OFFLINE1)?.slot)
    }

    @Test fun `onStopAnswered notifies changed only when a stop frees a slot`() {
        modes["first"] = CodeAccess.OFFLINE
        val first = requireNotNull(assignments.findOrAssign("first"))
        modes["first"] = CodeAccess.NONE
        assignments.applyModes()
        val before = changes

        stops.getValue(first)(false)
        assertEquals(before, changes)

        stops.getValue(first)(true)
        assertEquals(before + 1, changes)
    }

    private companion object {
        const val SETTLE_MS = 200L
    }
}

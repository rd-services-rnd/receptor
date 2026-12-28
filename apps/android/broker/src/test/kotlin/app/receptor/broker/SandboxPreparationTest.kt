package app.receptor.broker

import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.sandbox.SandboxPreparation
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SandboxPreparationTest {
    @get:Rule val files = TemporaryFolder()
    private val active = SandboxAssignment(SandboxSlot.OFFLINE1, 11, "active")
    private val kept = SandboxAssignment(SandboxSlot.ONLINE1, 12, "kept")
    private val unused = SandboxAssignment(SandboxSlot.OFFLINE2, 13, "unused")
    private val target = SandboxAssignment(SandboxSlot.ONLINE2, 14, "target")
    private val installed = listOf(active, kept, unused, target).associate { it.slot to it.uid }.toMutableMap()
    private val store = MemorySandboxStore()
    private val modes = mapOf("a" to CodeAccess.OFFLINE, "b" to CodeAccess.NONE, "c" to CodeAccess.OFFLINE)
    private val assignments = SandboxAssignments({ modes }, store, { installed }, { "new" }, { _, _ -> }, {})
    private val failures = mutableListOf<String>()

    private fun restart() = SandboxPreparation(assignments, store, { installed }) { failures += it }

    @Test fun preparedHomesKeepTheirFilesAcrossRestartsAndOnlyAnUnpreparedHomeIsCleared() = runBlocking {
        store.saveTrackingPrepared()
        store.save("a", active)
        store.keep("b", kept)
        store.save("c", unused)
        store.savePrepared(active.slot, active.id)
        store.savePrepared(kept.slot, kept.id)
        val first = files.newFile().apply { writeText("active") }
        val second = files.newFile().apply { writeText("kept") }
        val third = files.newFile().apply { writeText("stale") }
        assertTrue(restart().prepare("a", active) { first.delete() })
        assignments.switchTo("b", kept) { true }
        val restored = restart()
        assertTrue(restored.prepare("b", kept) { second.delete() })
        assertTrue(restored.prepare("c", unused) { third.delete() })
        assertEquals("active", first.readText())
        assertEquals("kept", second.readText())
        assertFalse(third.exists())
        assertEquals(unused.id, store.findPrepared(unused.slot))
    }

    @Test fun moveCopiesKeptFilesAndPublishesOnlyAfterSuccessfulCopy() = runBlocking {
        store.keep("b", kept)
        val source = files.newFile().apply { writeText("kept") }
        val destination = files.newFile()
        val homes = restart()
        assertTrue(assignments.reserve("b", target.slot))
        store.saveTrackingPrepared()
        store.savePrepared(kept.slot, kept.id)
        store.savePrepared(target.slot, "old")
        assertFalse(homes.move(kept, target, { assertNull(store.findPrepared(target.slot)); true }, { false }))
        assertNull(store.findPrepared(target.slot))
        assertTrue(homes.move(kept, target, { destination.delete() }, { source.copyTo(destination); true }))
        assertEquals(target.id, store.findPrepared(target.slot))
        assertEquals(SandboxAssignments.SwitchOutcome.SWITCHED, assignments.switchMovedHome("b", kept, target) { true })
        assertTrue(restart().prepare("b", target) { destination.delete() })
        assertEquals("kept", destination.readText())
    }

    @Test fun homesHeldWithoutTrackingAreRefusedAndNeverWiped() = runBlocking {
        store.save("a", active)
        store.keep("b", kept)
        assignments.trackPreparedIfNoneHeld()
        assertFalse(store.isTrackingPrepared())
        val homes = restart()
        assertFalse(homes.prepare("a", active) { error("unexpected wipe") })
        assertTrue(assignments.reserve("a", target.slot))
        assertFalse(homes.move(active, target, { error("unexpected wipe") }, { error("unexpected copy") }))
        assertEquals(active, assignments.findOwn("a"))
        assertEquals(List(2) { "Sandbox home left alone because its preparation is not tracked" }, failures)
    }

    @Test fun aPhoneThatHoldsNoHomeStartsTrackingBeforeItsFirstAssignment() = runBlocking {
        assignments.trackPreparedIfNoneHeld()
        val assigned = requireNotNull(assignments.findOrAssign("a"))
        assertTrue(restart().prepare("a", assigned) { true })
        assertEquals(assigned.id, store.findPrepared(assigned.slot))
        assertEquals(emptyList(), failures)
    }

    @Test fun removalAndUidChangeInvalidateMarkersIncludingKeptHomes() = runBlocking {
        store.save("a", active)
        store.keep("b", kept)
        store.savePrepared(active.slot, active.id)
        store.savePrepared(kept.slot, kept.id)
        assignments.onRemoved(active.slot, active.uid)
        installed[kept.slot] = kept.uid + 1
        assignments.applyModes()
        assertNull(store.findPrepared(active.slot))
        assertNull(store.findPrepared(kept.slot))
    }

    @Test fun aFailedWipeLeavesNoMarkerAndAStaleRequestCannotWipe() = runBlocking {
        store.save("c", unused)
        val homes = restart()
        store.saveTrackingPrepared()
        store.savePrepared(unused.slot, "old")
        assertFalse(homes.prepare("c", unused) { assertNull(store.findPrepared(unused.slot)); false })
        assertNull(store.findPrepared(unused.slot))
        assertFalse(homes.prepare("c", unused.copy(id = "stale")) { error("unexpected wipe") })
        installed.remove(unused.slot)
        assertFalse(homes.prepare("c", unused) { error("unexpected wipe") })
    }
}

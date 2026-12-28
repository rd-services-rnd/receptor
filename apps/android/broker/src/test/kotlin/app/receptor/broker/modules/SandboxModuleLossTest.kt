package app.receptor.broker.modules

import app.receptor.broker.sandbox.buildSandboxAssignments
import app.receptor.broker.MemorySandboxStore
import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.sandbox.SandboxRemovals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import receptor.core.features.Features
import receptor.core.modules.ModuleStatus
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.prefs.StoredAgent
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class SandboxModuleLossTest : ModuleTestBase() {
    private val assigned = SandboxAssignment(SandboxSlot.OFFLINE1, 10001, "assigned")
    private val kept = SandboxAssignment(SandboxSlot.ONLINE1, 10002, "kept")
    private val installed = mutableMapOf(assigned.slot to assigned.uid, kept.slot to kept.uid)
    private val blockedSlots = mutableSetOf<SandboxSlot>()
    private val storedAgents = mutableMapOf(
        "first" to StoredAgent.toStored(AgentRecord.build(AgentMode.TRUSTED)),
        "second" to StoredAgent.toStored(AgentRecord.build(AgentMode.CAREFUL)),
    )
    private val sandboxRows = MemorySandboxStore().apply {
        save("first", assigned)
        keep("second", kept)
        deleteStop(kept.slot)
    }
    private val stops = mutableListOf<SandboxAssignment>()
    private var nextId = 0

    @Test fun `startup keeps the saved assignment before discovery of an approved module`() = runBlocking {
        packages.add(RUNTIME, declaration("code/1"))
        approve(RUNTIME)
        val startingModules = InstalledModules(
            packages, records, { _, _, _ -> }, { error(it) }, {}, {}, Dispatchers.Unconfined,
        )
        val sandboxes = buildSandboxes { startingModules.features }

        sandboxes.applyModes()

        assertHeld(sandboxes)
        startingModules.rescan()
        assertEquals(assigned, sandboxes.findOrAssign("first"))
        assertEquals(mapOf("first" to assigned), sandboxes.listCurrent(assigned.slot))
        assertEquals(kept, sandboxes.findOwn("second"))
        assertEquals(0, nextId)
    }

    @Test fun `turning Code off and reapproving it preserves assigned and kept homes`() = runBlocking {
        val sandboxes = buildSandboxes { modules.features }
        packages.add(RUNTIME, declaration("code/1"))
        approve(RUNTIME)
        assertEquals(assigned, sandboxes.findOrAssign("first"))

        assertTrue(modules.turnOff(RUNTIME))
        sandboxes.applyModes()
        assertHeld(sandboxes)

        approve(RUNTIME)
        assertEquals(assigned, sandboxes.findOrAssign("first"))
        val target = sandboxes.buildTarget("second", kept.slot)
        assertEquals(kept, target)
        assertEquals(0, nextId)
    }

    @Test fun `a blocked Code module keeps both homes reserved`() = runBlocking {
        val sandboxes = buildSandboxes { modules.features }
        packages.add(RUNTIME, declaration("code/1"))
        approve(RUNTIME)
        packages.changeSigners(RUNTIME, setOf(REPLACEMENT), lineage = setOf(SIGNER, REPLACEMENT))

        modules.rescan()
        assertEquals(ModuleStatus.Blocked, modules.listInstalled().single().status)
        sandboxes.applyModes()

        assertHeld(sandboxes)
    }

    @Test fun `an untrusted installed sandbox stays reserved at the same uid`() = runBlocking {
        packages.add(RUNTIME, declaration("code/1"))
        approve(RUNTIME)
        val sandboxes = buildSandboxes { modules.features }
        blockedSlots += assigned.slot

        sandboxes.applyModes()

        assertHeld(sandboxes)
        blockedSlots.clear()
        assertEquals(assigned, sandboxes.findOrAssign("first"))
        assertEquals(mapOf("first" to assigned), sandboxes.listCurrent(assigned.slot))
        assertEquals(0, nextId)
    }

    @Test fun `an installed free slot is assigned only after Code approval`() = runBlocking {
        sandboxRows.delete("first")
        val sandboxes = buildSandboxes { modules.features }
        packages.add(RUNTIME, declaration("code/1"))
        modules.rescan()

        sandboxes.applyModes()

        assertNull(sandboxes.findOrAssign("first"))
        assertNull(sandboxes.findOwn("first"))
        assertEquals(0, nextId)
        approve(RUNTIME)
        assertEquals(assigned.copy(id = "new-1"), sandboxes.findOrAssign("first"))
    }

    @Test fun `sandbox replacement preserves the home and actual removal releases it while Code is absent`() {
        val sandboxes = buildSandboxes { Features.BASE }
        val ended = mutableListOf<String>()
        fun removePackage(assignment: SandboxAssignment, isUpdate: Boolean) = SandboxRemovals.onRemoved(
            isUpdate = isUpdate,
            deleteGrants = { ended += "grant" },
            endJobs = { ended += "job" },
            removeAssignment = { sandboxes.onRemoved(assignment.slot, assignment.uid) },
            recordEvent = {},
            onChanged = {},
        )

        listOf(assigned, kept).forEach { removePackage(it, isUpdate = true) }
        sandboxes.applyModes()

        assertHeld(sandboxes)
        listOf(assigned, kept).forEach {
            installed.remove(it.slot)
            removePackage(it, isUpdate = false)
        }
        assertNull(sandboxes.findOwn("first"))
        assertNull(sandboxes.findOwn("second"))
        assertEquals(List(4) { listOf("grant", "job") }.flatten(), ended)
    }

    private fun assertHeld(sandboxes: SandboxAssignments) {
        assertEquals(assigned, sandboxRows.find("first"))
        assertEquals(kept, sandboxRows.findKept("second"))
        assertFalse(sandboxes.reserve("second", assigned.slot))
        assertFalse(sandboxes.reserve("first", kept.slot))
        assertEquals(SandboxPlan.Refuse(CodeAccess.OFFLINE), sandboxes.getPlan(null, CodeAccess.OFFLINE))
        assertEquals(SandboxPlan.Refuse(CodeAccess.ONLINE), sandboxes.getPlan(null, CodeAccess.ONLINE))
        assertNull(sandboxes.findOrAssign("first"))
        assertTrue(sandboxes.listCurrent(assigned.slot).isEmpty())
        assertEquals("first", sandboxes.findAuditOwner(assigned.slot, assigned.id, storedAgents.keys.toList()))
        assertTrue(stops.isEmpty())
        assertEquals(0, nextId)
    }

    private fun buildSandboxes(getFeatures: () -> Features) = buildSandboxAssignments(
        listConnectionIds = { storedAgents.keys.toList() },
        findStoredAgent = { id -> StoredAgent.parse(storedAgents[id]) { error(it) } },
        getFeatures = getFeatures,
        store = sandboxRows,
        listInstalled = { installed.toMap() },
        isInstalledPeer = { slot, uid -> installed[slot] == uid && slot !in blockedSlots },
        newId = { "new-${++nextId}" },
        requestStop = { assignment, _ -> stops += assignment },
        recordEvent = {},
        onChanged = {},
    )

    private companion object {
        const val RUNTIME = "test.module.code"
    }
}

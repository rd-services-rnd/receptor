package app.receptor.broker

import app.receptor.broker.sandbox.SandboxAssignments
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SandboxAssignmentPlanningTest {
    @Test fun `reconciling a saved assignment checks its installed uid before its slot kind`() {
        for (slot in SandboxSlot.entries) {
            for (code in CodeAccess.entries) {
                for (uid in listOf(null, SAVED_UID, REPLACEMENT_UID)) {
                    checkReconciliation(slot, code, uid, useApplyModes = true)
                    if (code.runsCode) checkReconciliation(slot, code, uid, useApplyModes = false)
                }
            }
        }
    }

    @Test fun `planning distinguishes a free slot from assigned kept retiring and reserved slots`() {
        for (slot in listOf(SandboxSlot.OFFLINE1, SandboxSlot.ONLINE1)) {
            val code = if (slot.hasInternet) CodeAccess.ONLINE else CodeAccess.OFFLINE
            for (hold in Hold.entries) {
                val rig = Rig(mapOf("first" to CodeAccess.NONE, "second" to code), mapOf(slot to SAVED_UID))
                val current = SandboxAssignment(slot, SAVED_UID, "saved")
                when (hold) {
                    Hold.FREE -> Unit
                    Hold.ASSIGNED -> rig.store.save("first", current)
                    Hold.KEPT -> rig.store.keep("first", current)
                    Hold.RETIRING -> rig.store.retire("first", current)
                    Hold.RESERVED -> assertTrue(rig.assignments.reserve("first", slot))
                    Hold.UNINSTALLING -> rig.assignments.holdForUninstall(slot)
                }
                val expected = if (hold == Hold.FREE) SandboxPlan.Reuse(slot, null) else SandboxPlan.Refuse(code)
                assertEquals(expected, rig.assignments.getPlan("second", code), "$slot $hold")
            }
        }
    }

    private fun checkReconciliation(slot: SandboxSlot, code: CodeAccess, uid: Int?, useApplyModes: Boolean) {
        val installed = if (uid == null) emptyMap() else mapOf(slot to uid)
        val rig = Rig(mapOf("first" to code, "second" to code), installed)
        val saved = SandboxAssignment(slot, SAVED_UID, "saved")
        rig.store.save("first", saved)

        if (useApplyModes) rig.assignments.applyModes() else rig.assignments.findOrAssign("first")

        val fits = code.runsCode && slot.hasInternet == (code == CodeAccess.ONLINE)
        val expected = when {
            !fits || uid == null -> null
            uid == SAVED_UID -> saved
            else -> SandboxAssignment(slot, uid, "new")
        }
        val stopping = if (uid == SAVED_UID && !fits) saved else null
        val case = "$slot $code $uid applyModes=$useApplyModes"
        assertEquals(expected, rig.store.find("first"), case)
        assertEquals(null, rig.store.find("second"), case)
        assertEquals(stopping, rig.store.findStop(slot), case)
        assertEquals(listOfNotNull(stopping), rig.stops, case)
        assertEquals(if (uid != SAVED_UID) 1 else 0, rig.events.size, case)
        assertEquals(if (stopping != null && !slot.hasInternet) "first" else null, rig.store.findRetiredAuditOwner(slot, saved.id), case)
    }

    private class Rig(modes: Map<String, CodeAccess>, installed: Map<SandboxSlot, Int>) {
        val store = MemorySandboxStore()
        val stops = mutableListOf<SandboxAssignment>()
        val events = mutableListOf<String>()
        val assignments = SandboxAssignments({ modes }, store, { installed }, { "new" }, { assignment, _ -> stops += assignment }, { events += it })
    }

    private enum class Hold { FREE, ASSIGNED, KEPT, RETIRING, RESERVED, UNINSTALLING }

    private companion object {
        const val SAVED_UID = 10001
        const val REPLACEMENT_UID = 10002
    }
}

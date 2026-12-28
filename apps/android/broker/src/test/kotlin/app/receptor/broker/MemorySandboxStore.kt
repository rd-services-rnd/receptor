package app.receptor.broker

import app.receptor.broker.sandbox.SandboxAssignments
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot

class MemorySandboxStore : SandboxAssignments.Store {
    private val assigned = mutableMapOf<String, SandboxAssignment>()
    private val retiring = mutableMapOf<SandboxSlot, SandboxAssignment>()
    private val kept = mutableMapOf<String, SandboxAssignment>()
    private val auditOwners = mutableMapOf<Pair<SandboxSlot, String>, String>()
    private val prepared = mutableMapOf<SandboxSlot, String>()
    private var isTracking = false

    override fun find(connectionId: String) = assigned[connectionId]
    override fun save(connectionId: String, assignment: SandboxAssignment) { assigned[connectionId] = assignment }
    override fun delete(connectionId: String) { assigned.remove(connectionId) }
    override fun findStop(slot: SandboxSlot) = retiring[slot]
    override fun deleteStop(slot: SandboxSlot) { retiring.remove(slot) }
    override fun retire(connectionId: String, assignment: SandboxAssignment) {
        retiring[assignment.slot] = assignment
        delete(connectionId)
    }
    override fun findKept(connectionId: String) = kept[connectionId]
    override fun keep(connectionId: String, assignment: SandboxAssignment) {
        kept[connectionId] = assignment
        retire(connectionId, assignment)
    }
    override fun restoreKept(connectionId: String, assignment: SandboxAssignment) {
        assigned[connectionId] = assignment
        deleteKept(connectionId)
        if (retiring[assignment.slot] == assignment) retiring.remove(assignment.slot)
    }
    override fun retireKept(connectionId: String, assignment: SandboxAssignment) {
        retiring[assignment.slot] = assignment
        deleteKept(connectionId)
    }
    override fun deleteKept(connectionId: String) { kept.remove(connectionId) }
    override fun saveRetiredAuditOwner(assignment: SandboxAssignment, connectionId: String) {
        auditOwners[assignment.slot to assignment.id] = connectionId
    }

    override fun findRetiredAuditOwner(slot: SandboxSlot, assignmentId: String) = auditOwners[slot to assignmentId]

    override fun isTrackingPrepared(): Boolean = isTracking

    override fun saveTrackingPrepared() {
        isTracking = true
    }

    override fun findPrepared(slot: SandboxSlot): String? = prepared[slot]

    override fun savePrepared(slot: SandboxSlot, assignmentId: String) {
        require(assignmentId.isNotBlank()) { "a prepared assignment id cannot be blank" }
        prepared[slot] = assignmentId
    }

    override fun deletePrepared(slot: SandboxSlot) {
        prepared.remove(slot)
    }

    override fun <T> transaction(write: () -> T): T {
        val before = Triple(assigned.toMap(), retiring.toMap(), kept.toMap())
        val beforeAuditOwners = auditOwners.toMap()
        val beforePrepared = prepared.toMap()
        val beforeTracking = isTracking
        try {
            return write()
        } catch (e: Exception) {
            restore(assigned, before.first)
            restore(retiring, before.second)
            restore(kept, before.third)
            restore(auditOwners, beforeAuditOwners)
            restore(prepared, beforePrepared)
            isTracking = beforeTracking
            throw e
        }
    }

    private fun <K, V> restore(rows: MutableMap<K, V>, before: Map<K, V>) {
        rows.clear()
        rows.putAll(before)
    }
}

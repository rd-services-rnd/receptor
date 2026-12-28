package app.receptor.broker.sandbox

import app.receptor.broker.BrokerLog
import app.receptor.broker.storage.Db
import receptor.core.prefs.StoredKey.Family
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.prefs.StoredSandbox
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot

internal fun SandboxAssignments.Store.listOccupiedSlots(connectionIds: Set<String>): Set<SandboxSlot> = buildSet {
    connectionIds.forEach { connectionId ->
        find(connectionId)?.let { add(it.slot) }
        findKept(connectionId)?.let { add(it.slot) }
    }
    SandboxSlot.entries.filterTo(this) { findStop(it) != null }
}

class SandboxAssignmentStore(private val db: Db) : SandboxAssignments.Store {
    override fun find(connectionId: String): SandboxAssignment? = findAt(Family.SANDBOX, connectionId)

    override fun save(connectionId: String, assignment: SandboxAssignment) =
        db.writeForConnection(connectionId) { saveAt(Family.SANDBOX, connectionId, assignment) }

    override fun delete(connectionId: String) = db.delete(Family.SANDBOX.toKey(connectionId))

    override fun findStop(slot: SandboxSlot): SandboxAssignment? = findAt(Family.SANDBOX_STOP, slot.key)

    override fun deleteStop(slot: SandboxSlot) = db.delete(Family.SANDBOX_STOP.toKey(slot.key))

    override fun retire(connectionId: String, assignment: SandboxAssignment) {
        db.transaction {
            saveAt(Family.SANDBOX_STOP, assignment.slot.key, assignment)
            delete(connectionId)
        }
    }

    override fun findKept(connectionId: String): SandboxAssignment? = findAt(Family.SANDBOX_KEPT, connectionId)

    override fun keep(connectionId: String, assignment: SandboxAssignment) {
        db.writeForConnection(connectionId) {
            saveAt(Family.SANDBOX_KEPT, connectionId, assignment)
            retire(connectionId, assignment)
        }
    }

    override fun restoreKept(connectionId: String, assignment: SandboxAssignment) {
        db.writeForConnection(connectionId) {
            saveAt(Family.SANDBOX, connectionId, assignment)
            deleteKept(connectionId)
            if (findStop(assignment.slot) == assignment) deleteStop(assignment.slot)
        }
    }

    override fun retireKept(connectionId: String, assignment: SandboxAssignment) {
        db.transaction {
            saveAt(Family.SANDBOX_STOP, assignment.slot.key, assignment)
            deleteKept(connectionId)
        }
    }

    override fun deleteKept(connectionId: String) = db.delete(Family.SANDBOX_KEPT.toKey(connectionId))

    override fun saveRetiredAuditOwner(assignment: SandboxAssignment, connectionId: String) =
        db.save(auditOwnerKey(assignment.slot, assignment.id), connectionId)

    override fun findRetiredAuditOwner(slot: SandboxSlot, assignmentId: String): String? =
        db.find(auditOwnerKey(slot, assignmentId))?.takeIf(String::isNotBlank)

    override fun isTrackingPrepared(): Boolean = db.find(Fixed.SANDBOX_PREPARATION_TRACKED) == TRACKED_VALUE

    override fun saveTrackingPrepared() = db.save(Fixed.SANDBOX_PREPARATION_TRACKED, TRACKED_VALUE)

    override fun findPrepared(slot: SandboxSlot): String? =
        db.find(Family.SANDBOX_PREPARED.toKey(slot.key))?.takeIf(String::isNotBlank)

    override fun savePrepared(slot: SandboxSlot, assignmentId: String) {
        require(assignmentId.isNotBlank()) { "a prepared assignment id cannot be blank" }
        db.save(Family.SANDBOX_PREPARED.toKey(slot.key), assignmentId)
    }

    override fun deletePrepared(slot: SandboxSlot) = db.delete(Family.SANDBOX_PREPARED.toKey(slot.key))

    private fun auditOwnerKey(slot: SandboxSlot, assignmentId: String) =
        Family.SANDBOX_RETIRED_AUDIT_OWNER.toKey("${slot.key}:$assignmentId")

    override fun <T> transaction(write: () -> T): T = db.auditedWrites.transaction(write)

    private fun findAt(family: Family, id: String): SandboxAssignment? = StoredSandbox.parse(db.find(family.toKey(id)), BrokerLog::recordFailure)

    private fun saveAt(family: Family, id: String, assignment: SandboxAssignment) = db.save(family.toKey(id), StoredSandbox.toStored(assignment))

    private companion object {
        const val TRACKED_VALUE = "1"
    }
}

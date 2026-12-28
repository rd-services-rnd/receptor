package app.receptor.broker.sandbox

import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot

class SandboxAssignments internal constructor(
    private val listCodeByConnection: () -> Map<String, CodeAccess>,
    private val store: Store,
    private val listInstalled: () -> Map<SandboxSlot, Int>,
    private val newId: () -> String,
    private val requestStop: (SandboxAssignment, (Boolean) -> Unit) -> Unit,
    private val recordEvent: (String) -> Unit,
    private val onChanged: () -> Unit = {},
    private val getCodeCeiling: () -> CodeAccess = { CodeAccess.ONLINE },
    private val listConnectionIds: () -> Collection<String> = { listCodeByConnection().keys },
    private val isInstalledPeer: (SandboxSlot, Int) -> Boolean = { _, _ -> true },
) {
    interface Store : SandboxPreparationStore {
        fun find(connectionId: String): SandboxAssignment?
        fun save(connectionId: String, assignment: SandboxAssignment)
        fun delete(connectionId: String)
        fun findStop(slot: SandboxSlot): SandboxAssignment?
        fun deleteStop(slot: SandboxSlot)
        fun retire(connectionId: String, assignment: SandboxAssignment)
        fun findKept(connectionId: String): SandboxAssignment?
        fun keep(connectionId: String, assignment: SandboxAssignment)
        fun restoreKept(connectionId: String, assignment: SandboxAssignment)
        fun retireKept(connectionId: String, assignment: SandboxAssignment)
        fun deleteKept(connectionId: String)
        fun saveRetiredAuditOwner(assignment: SandboxAssignment, connectionId: String)
        fun findRetiredAuditOwner(slot: SandboxSlot, assignmentId: String): String?
        fun <T> transaction(write: () -> T): T
    }

    enum class SwitchOutcome { SWITCHED, SLOT_TAKEN, NOT_SAVED }

    private val stopping = mutableSetOf<SandboxAssignment>()
    private class PauseStop(val assignment: SandboxAssignment)

    private val pauseStops = mutableMapOf<String, PauseStop>()
    private val reserved = mutableMapOf<SandboxSlot, String>()
    private val uninstalling = mutableMapOf<SandboxSlot, Int>()

    @Synchronized
    fun applyModes() {
        val installed = listInstalled()
        val agents = listCodeByConnection()
        val held = listHeld(agents, installed)
        requestPendingStops(installed)
        val taken = listTaken(agents.keys, held)
        val eligible = listEligibleSlots(installed)
        val ceiling = getCodeCeiling()
        agents.forEach { (connectionId, code) ->
            if (connectionId !in held) {
                assign(connectionId, CodeAccess.toNarrower(code, ceiling), eligible, taken)?.let { taken += it.slot }
            }
        }
    }

    @Synchronized
    fun findOrAssign(connectionId: String): SandboxAssignment? {
        val agents = listCodeByConnection()
        val code = agents[connectionId] ?: return null
        val installed = listInstalled()
        val held = listHeld(agents, installed)
        requestPendingStops(installed)
        val effectiveCode = CodeAccess.toNarrower(code, getCodeCeiling())
        val own = held[connectionId]
        if (own != null) return own.takeIf { isEligible(it, effectiveCode) }
        return assign(connectionId, effectiveCode, listEligibleSlots(installed), listTaken(agents.keys, held))
    }

    @Synchronized
    fun findOwn(connectionId: String): SandboxAssignment? = store.find(connectionId) ?: store.findKept(connectionId)

    @Synchronized
    fun getPlan(connectionId: String?, code: CodeAccess): SandboxPlan {
        val own = connectionId?.let(::findOwn)
        val taken = listTaken(listCodeByConnection().keys - setOfNotNull(connectionId), held = emptyMap()) - setOfNotNull(own?.slot)
        return SandboxPlan.decide(code, listEligibleSlots(listInstalled()).keys, taken, own?.slot)
    }

    @Synchronized
    fun reserve(connectionId: String, slot: SandboxSlot): Boolean {
        if (slot in reserved || isHeldByAnother(connectionId, slot)) return false
        reserved[slot] = connectionId
        return true
    }

    @Synchronized
    fun release(connectionId: String, slot: SandboxSlot) {
        reserved.remove(slot, connectionId)
    }

    @Synchronized
    fun canMoveHome(from: SandboxAssignment, to: SandboxAssignment): Boolean {
        val connectionId = reserved[to.slot] ?: return false
        val connections = listCodeByConnection().keys
        if (connectionId !in connections || findOwn(connectionId) != from) return false
        if (to.slot in listOccupied(connections, emptyMap())) return false
        val installed = listEligibleSlots(listInstalled())
        return installed[from.slot] == from.uid && installed[to.slot] == to.uid
    }

    @Synchronized
    fun switchMovedHome(connectionId: String, from: SandboxAssignment, to: SandboxAssignment, saveIfUnchanged: () -> Boolean): SwitchOutcome {
        if (reserved[to.slot] != connectionId || !canMoveHome(from, to)) return SwitchOutcome.SLOT_TAKEN
        return switchTo(connectionId, to, saveIfUnchanged)
    }

    @Synchronized
    fun buildTarget(connectionId: String, slot: SandboxSlot): SandboxAssignment? {
        val uid = listInstalled()[slot] ?: return null
        if (!isInstalledPeer(slot, uid)) return null
        findOwn(connectionId)?.takeIf { it.slot == slot && it.uid == uid }?.let { return it }
        return SandboxAssignment(slot, uid, newId())
    }

    @Synchronized
    fun switchTo(connectionId: String, target: SandboxAssignment, saveIfUnchanged: () -> Boolean): SwitchOutcome {
        if (isHeldByAnother(connectionId, target.slot)) return SwitchOutcome.SLOT_TAKEN
        val isSaved = store.transaction {
            if (!saveIfUnchanged()) return@transaction false
            saveTarget(connectionId, target)
            true
        }
        if (!isSaved) return SwitchOutcome.NOT_SAVED
        requestPendingStops(listInstalled())
        return SwitchOutcome.SWITCHED
    }

    @Synchronized
    fun keepThen(connectionId: String, saveIfUnchanged: () -> Boolean): Boolean {
        val isSaved = store.transaction {
            if (!saveIfUnchanged()) return@transaction false
            store.find(connectionId)?.let { store.keep(connectionId, it) }
            true
        }
        if (isSaved) requestPendingStops(listInstalled())
        return isSaved
    }

    @Synchronized
    fun <T> retireAllThen(connectionId: String, deleteConnection: () -> T): T = store.transaction {
        val current = store.find(connectionId)
        val kept = store.findKept(connectionId)
        listOfNotNull(current, kept).distinct().forEach { saveOfflineAuditOwner(connectionId, it) }
        current?.let { store.retire(connectionId, it) }
        kept?.let { store.retireKept(connectionId, it) }
        deleteConnection()
    }

    @Synchronized
    fun findKeptSlot(connectionId: String): SandboxSlot? = store.findKept(connectionId)?.slot

    fun endAppInfoVisits() {
        synchronized(this) { uninstalling.keys.toList() }.forEach(::endUninstall)
    }

    @Synchronized
    fun holdForUninstall(slot: SandboxSlot) {
        listInstalled()[slot]?.let { uid -> uninstalling[slot] = uid }
    }

    fun endUninstall(slot: SandboxSlot) {
        val isEnded = synchronized(this) { uninstalling.remove(slot) != null }
        if (isEnded) onChanged()
    }

    @Synchronized
    fun listCurrent(slot: SandboxSlot): Map<String, SandboxAssignment> {
        val ceiling = getCodeCeiling()
        return listCodeByConnection().mapNotNull { (connectionId, code) ->
            if (!SandboxAssignment.fits(slot, CodeAccess.toNarrower(code, ceiling))) return@mapNotNull null
            store.find(connectionId)?.takeIf { it.slot == slot && isInstalledPeer(slot, it.uid) }?.let { connectionId to it }
        }.toMap()
    }

    @Synchronized
    fun findAuditOwner(slot: SandboxSlot, assignmentId: String, connectionIds: List<String>): String? {
        connectionIds.firstOrNull { id ->
            store.find(id)?.let { it.slot == slot && it.id == assignmentId } == true
        }?.let { return it }
        return connectionIds.firstOrNull { id ->
            store.findKept(id)?.let { it.slot == slot && it.id == assignmentId } == true
        } ?: store.findRetiredAuditOwner(slot, assignmentId)
    }

    @Synchronized
    fun stopForPause(connectionId: String) {
        val assignment = store.find(connectionId) ?: return
        val stop = PauseStop(assignment)
        pauseStops[connectionId] = stop
        requestPauseStop(connectionId, stop)
    }

    @Synchronized
    fun cancelStopForPause(connectionId: String) {
        pauseStops.remove(connectionId)
    }

    @Synchronized
    fun onRemoved(slot: SandboxSlot, uid: Int) {
        val connections = listConnectionIds()
        connections.filter { store.find(it)?.let { a -> a.slot == slot && a.uid == uid } == true }.forEach(store::delete)
        connections.forEach { connectionId ->
            if (store.findKept(connectionId)?.let { it.slot == slot && it.uid == uid } == true) store.deleteKept(connectionId)
        }
        if (store.findStop(slot)?.uid == uid) store.deleteStop(slot)
        if (listHeldAssignments().none { it.slot == slot }) store.deletePrepared(slot)
        uninstalling.remove(slot, uid)
    }

    private fun listHeldAssignments(): List<SandboxAssignment> = buildList {
        listConnectionIds().forEach { connectionId ->
            store.find(connectionId)?.let(::add)
            store.findKept(connectionId)?.let(::add)
        }
    }

    @Synchronized
    internal fun trackPreparedIfNoneHeld() {
        if (!store.isTrackingPrepared() && listHeldAssignments().isEmpty()) store.saveTrackingPrepared()
    }

    @Synchronized
    internal fun canPrepare(connectionId: String, assignment: SandboxAssignment): Boolean =
        store.find(connectionId) == assignment && assignment.slot !in uninstalling &&
            listInstalled()[assignment.slot] == assignment.uid && isInstalledPeer(assignment.slot, assignment.uid)

    @Synchronized
    fun requestPendingStops() = requestPendingStops(listInstalled())

    private fun saveTarget(connectionId: String, target: SandboxAssignment) {
        val current = store.find(connectionId)
        val kept = store.findKept(connectionId)
        when {
            kept == target -> store.restoreKept(connectionId, target)
            else -> {
                kept?.let {
                    saveOfflineAuditOwner(connectionId, it)
                    store.retireKept(connectionId, it)
                }
                current?.takeIf { it != target }?.let {
                    saveOfflineAuditOwner(connectionId, it)
                    store.retire(connectionId, it)
                }
                store.save(connectionId, target)
            }
        }
    }

    private fun saveOfflineAuditOwner(connectionId: String, assignment: SandboxAssignment) {
        if (!assignment.slot.hasInternet) store.saveRetiredAuditOwner(assignment, connectionId)
    }

    private fun isHeldByAnother(connectionId: String, slot: SandboxSlot): Boolean {
        val reservedBy = reserved[slot]
        if (reservedBy != null && reservedBy != connectionId) return true
        if (slot in uninstalling) return true
        val pendingStop = store.findStop(slot)
        if (pendingStop != null && pendingStop != store.findKept(connectionId)) return true
        return (listCodeByConnection().keys - connectionId).any { store.find(it)?.slot == slot || store.findKept(it)?.slot == slot }
    }

    private fun listTaken(connections: Set<String>, held: Map<String, SandboxAssignment>): MutableSet<SandboxSlot> =
        listOccupied(connections, held).toMutableSet().apply { addAll(reserved.keys) }

    private fun listOccupied(connections: Set<String>, held: Map<String, SandboxAssignment>): Set<SandboxSlot> = buildSet {
        held.values.mapTo(this) { it.slot }
        addAll(store.listOccupiedSlots(connections))
        addAll(uninstalling.keys)
    }

    private fun requestPendingStops(installed: Map<SandboxSlot, Int>) {
        uninstalling.entries.removeAll { (slot, uid) -> installed[slot] != uid }
        for (slot in SandboxSlot.entries) {
            val pending = store.findStop(slot) ?: continue
            if (installed[slot] != pending.uid) {
                store.deleteStop(slot)
                if (store.findPrepared(slot) == pending.id) store.deletePrepared(slot)
                continue
            }
            if (isInstalledPeer(slot, pending.uid) && stopping.add(pending)) {
                requestStop(pending) { isStopped -> onStopAnswered(pending, isStopped) }
            }
        }
        pauseStops.entries.removeAll { (connectionId, stop) -> store.find(connectionId) != stop.assignment }
        pauseStops.toList().forEach { (connectionId, stop) -> requestPauseStop(connectionId, stop) }
    }

    private fun onStopAnswered(pending: SandboxAssignment, isStopped: Boolean) {
        val freed = synchronized(this) {
            stopping.remove(pending)
            val shouldDelete = isStopped && store.findStop(pending.slot) == pending
            if (shouldDelete) store.deleteStop(pending.slot)
            shouldDelete
        }
        if (freed) onChanged()
    }

    private fun requestPauseStop(connectionId: String, stop: PauseStop) {
        if (stopping.add(stop.assignment)) requestStop(stop.assignment) { isStopped -> onPauseStopAnswered(connectionId, stop, isStopped) }
    }

    @Synchronized
    private fun onPauseStopAnswered(connectionId: String, answered: PauseStop, isStopped: Boolean) {
        stopping.remove(answered.assignment)
        val current = pauseStops[connectionId] ?: return
        if (current !== answered) return requestPauseStop(connectionId, current)
        if (isStopped) pauseStops.remove(connectionId) else recordEvent(PAUSE_STOP_RETRY_EVENT)
    }

    private fun listHeld(agents: Map<String, CodeAccess>, installed: Map<SandboxSlot, Int>): Map<String, SandboxAssignment> =
        agents.mapNotNull { (connectionId, code) ->
            store.findKept(connectionId)?.let { kept ->
                if (installed[kept.slot] != kept.uid && store.findPrepared(kept.slot) == kept.id) store.deletePrepared(kept.slot)
            }
            val current = store.find(connectionId) ?: return@mapNotNull null
            when {
                installed[current.slot] != current.uid -> {
                    store.delete(connectionId)
                    if (store.findPrepared(current.slot) == current.id) store.deletePrepared(current.slot)
                    recordEvent("Sandbox assignment dropped because its package is gone")
                    null
                }
                !SandboxAssignment.fits(current.slot, code) -> {
                    saveOfflineAuditOwner(connectionId, current)
                    store.retire(connectionId, current)
                    null
                }
                else -> connectionId to current
            }
        }.toMap()

    private fun isEligible(assignment: SandboxAssignment, code: CodeAccess): Boolean =
        SandboxAssignment.fits(assignment.slot, code) && isInstalledPeer(assignment.slot, assignment.uid)

    private fun listEligibleSlots(installed: Map<SandboxSlot, Int>): Map<SandboxSlot, Int> =
        installed.filter { (slot, uid) -> isInstalledPeer(slot, uid) }

    private fun assign(connectionId: String, code: CodeAccess, installed: Map<SandboxSlot, Int>, taken: Set<SandboxSlot>): SandboxAssignment? {
        val slot = (SandboxPlan.decide(code, installed.keys, taken, own = null) as? SandboxPlan.Reuse)?.slot ?: return null
        val assignment = SandboxAssignment(slot, installed.getValue(slot), newId())
        store.save(connectionId, assignment)
        return assignment
    }

    companion object {
        const val PAUSE_STOP_RETRY_EVENT = "Paused agent's sandbox stop will be asked again"
    }
}

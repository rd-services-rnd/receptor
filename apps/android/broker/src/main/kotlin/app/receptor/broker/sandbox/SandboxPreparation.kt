package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import receptor.core.FailureRecorder
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPreparationPlan
import receptor.core.sandbox.SandboxPreparationPlan.AccessDecision
import receptor.core.sandbox.SandboxPreparationPlan.MoveDecision
import receptor.core.sandbox.SandboxSlot

internal class SandboxPreparation(
    private val assignments: SandboxAssignments,
    private val store: SandboxPreparationStore,
    private val listInstalled: () -> Map<SandboxSlot, Int>,
    private val recordFailure: FailureRecorder,
) {
    constructor(app: BrokerApp) : this(
        app.sandboxes, app.sandboxStore, app.peers::listInstalledSandboxUids, BrokerLog::recordFailure,
    )

    private val operations = Mutex()

    suspend fun prepare(
        connectionId: String,
        assignment: SandboxAssignment,
        wipe: suspend () -> Boolean,
    ): Boolean = operations.withLock {
        fun isCurrent() = assignments.canPrepare(connectionId, assignment)
        val decision = synchronized(assignments) {
            if (!isCurrent()) return@withLock false
            SandboxPreparationPlan.decideAccess(store.isTrackingPrepared(), assignment, listInstalled()[assignment.slot],
                store.findPrepared(assignment.slot))
        }
        when (decision) {
            AccessDecision.Ready -> true
            AccessDecision.WipeAndPrepare -> initialise(assignment, ::isCurrent, wipe)
            AccessDecision.RefuseUntracked -> refuseUntracked()
            AccessDecision.RefuseUidMismatch -> false
        }
    }

    suspend fun move(
        from: SandboxAssignment,
        to: SandboxAssignment,
        wipeTarget: suspend () -> Boolean,
        copyHome: suspend () -> Boolean,
    ): Boolean = operations.withLock {
        fun isCurrent() = assignments.canMoveHome(from, to)
        val decision = synchronized(assignments) {
            if (!isCurrent()) return@withLock false
            SandboxPreparationPlan.decideMove(store.isTrackingPrepared(), from, to, listInstalled(), store.findPrepared(from.slot))
        }
        when (decision) {
            is MoveDecision.Proceed -> initialise(to, ::isCurrent) {
                wipeTarget() && (!decision.copyFromSource || (isCurrent() && copyHome()))
            }
            MoveDecision.RefuseUntracked -> refuseUntracked()
            MoveDecision.RefuseUidMismatch -> false
        }
    }

    private fun refuseUntracked(): Boolean {
        recordFailure("Sandbox home left alone because its preparation is not tracked")
        return false
    }

    private suspend fun initialise(
        target: SandboxAssignment,
        isCurrent: () -> Boolean,
        writeHome: suspend () -> Boolean,
    ): Boolean {
        synchronized(assignments) {
            if (!isCurrent()) return false
            store.deletePrepared(target.slot)
        }
        if (!writeHome()) return false
        synchronized(assignments) {
            if (!isCurrent()) return false
            store.savePrepared(target.slot, target.id)
        }
        return true
    }
}

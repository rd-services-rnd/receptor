package app.receptor.broker.remote

import app.receptor.broker.BrokerApp
import app.receptor.broker.connection.ShellChange
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.policy.PausedBy
import receptor.core.remote.ConnectionRef
import receptor.core.remote.RemoteNarrowing

class BrokerNarrowingDoors(private val app: BrokerApp) : NarrowingDoors {
    override fun pause(action: AuditAction) = app.pause(PausedBy.DASHBOARD, action, ShellChange.AFTER_REPLY)

    override fun pauseAgent(ref: ConnectionRef, action: AuditAction) {
        if (app.auth.applyToCurrentConnection(ref.value) { app.agentPauses.pause(it, action) }) return
        recordMissingConnection(ref, action)
    }

    override fun signOut(ref: ConnectionRef) {
        val id = app.auth.signOut(ref.value) ?: return
        app.sessions.forget(id)
        app.changed()
    }

    override fun revoke(ref: ConnectionRef, action: AuditAction) {
        if (app.auth.applyToCurrentConnection(ref.value) { app.disconnect(it, action) }) return
        recordMissingConnection(ref, action)
    }

    private fun recordMissingConnection(ref: ConnectionRef, action: AuditAction) {
        app.audit.record(AuditActor.OWNER, action, ref.value, RemoteNarrowing.NO_SUCH_CONNECTION_OUTCOME)
        app.changed()
    }

    override fun disconnectAll(action: AuditAction) = app.disconnectAll(action)
}

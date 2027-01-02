package app.receptor.broker.agents

import app.receptor.broker.BrokerApp
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.remote.endFileLinks
import app.receptor.broker.sandbox.SandboxAssignments
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.auth.Connection
import receptor.core.prefs.StoredKey

class AgentPauses internal constructor(
    private val findConnection: (String) -> Connection?,
    private val listConnectionIds: () -> List<String>,
    private val isPauseSaved: (String) -> Boolean,
    private val writePauseIfConnected: (String, Boolean) -> Boolean,
    private val endCallsJobsAndApprovals: (Connection) -> Unit,
    private val sandboxes: () -> SandboxAssignments,
    private val recordAndPublishChange: (AuditAction, Connection) -> Unit,
    private val clearNotice: (String) -> Unit = {},
) {
    constructor(app: BrokerApp) : this(
        findConnection = { id -> app.auth.connections().firstOrNull { it.id == id } },
        listConnectionIds = { app.auth.connections().map { it.id } },
        isPauseSaved = { app.db.find(key(it)) != null },
        writePauseIfConnected = { id, isPaused ->
            app.auditedWrites.transaction {
                app.db.writeIfConnectionExists(id) {
                    if (isPaused) app.db.save(key(id), true.toString()) else app.db.delete(key(id))
                    app.db.endFileLinks(id)
                } != null
            }
        },
        endCallsJobsAndApprovals = { connection ->
            app.camera.end(connection.id)
            app.callGrants.deleteForConnection(connection.grant)
            app.sessions.endJobsForConnection(connection.id)
            app.approvals.endForPausedAgent(connection.id)
        },
        sandboxes = { app.sandboxes },
        recordAndPublishChange = { action, connection ->
            app.places.invalidate()
            app.audit.record(AuditActor.OWNER, action, connection.name)
            app.changed()
        },
        clearNotice = { BrokerNotifications.clearAgentPaused(app, it) },
    )

    fun isPaused(connectionId: String): Boolean = isPauseSaved(connectionId)

    fun pause(connectionId: String, action: AuditAction = AuditAction.AGENT_PAUSE): Boolean =
        update(connectionId, isPaused = true, action)

    fun resumeFromOwner(connectionId: String) {
        update(connectionId, isPaused = false, AuditAction.AGENT_RESUME)
    }

    fun endForDeletedConnection(connection: Connection) {
        endCallsJobsAndApprovals(connection)
        clearNotice(connection.id)
    }

    fun endForSignOut(connection: Connection) {
        endCallsJobsAndApprovals(connection)
        sandboxes().stopForPause(connection.id)
    }

    fun stopSandboxesOfPausedAgents() = synchronized(this) {
        listConnectionIds().filter(isPauseSaved).forEach { sandboxes().stopForPause(it) }
    }

    fun stopEverySandbox() = synchronized(this) {
        listConnectionIds().forEach { sandboxes().stopForPause(it) }
    }

    fun cancelStopsOfAgentsNotPaused() = synchronized(this) {
        listConnectionIds().filterNot(isPauseSaved).forEach { sandboxes().cancelStopForPause(it) }
    }

    private fun update(connectionId: String, isPaused: Boolean, action: AuditAction): Boolean =
        synchronized(this) {
            val connection = findConnection(connectionId) ?: return@synchronized false
            if (isPaused(connectionId) == isPaused) return@synchronized true
            if (!writePauseIfConnected(connectionId, isPaused)) return@synchronized false
            if (isPaused) {
                endCallsJobsAndApprovals(connection)
                sandboxes().stopForPause(connectionId)
            } else {
                sandboxes().cancelStopForPause(connectionId)
                clearNotice(connectionId)
            }
            recordAndPublishChange(action, connection)
            true
        }

    private companion object {
        fun key(connectionId: String) = StoredKey.Family.AGENT_PAUSED.toKey(connectionId)
    }
}

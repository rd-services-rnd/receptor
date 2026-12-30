package app.receptor.broker.abilities

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.notify.clearPermissionRequest
import app.receptor.broker.notify.showPermissionRequest
import app.receptor.broker.storage.Db
import receptor.core.abilities.AbilityId
import receptor.core.abilities.PermissionRequest
import receptor.core.abilities.PermissionRequestDecision
import receptor.core.abilities.PermissionRequestLog
import receptor.core.abilities.PermissionRequests
import receptor.core.audit.AgentAuditDetail
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.auth.Connection
import receptor.core.prefs.StoredKey

internal class OwnerPermissionRequests(private val app: BrokerApp) : PermissionRequests {
    override val ownerName: String get() = app.prefs.ownerName

    override fun isOnThisPhone(ability: AbilityId): Boolean = ability in Abilities.listAvailable(app)

    override fun canUse(connectionId: String, ability: AbilityId): Boolean =
        Abilities.toChoice(app.prefs, connectionId, ability).isOn &&
            Abilities.listUnusable(Abilities.getGrantFacts(app), setOf(ability)).isEmpty()

    override fun decide(wanted: PermissionRequest): PermissionRequestDecision {
        deleteMet()
        val now = app.clock.now()
        return app.auditedWrites.transaction {
            val log = app.db.getPermissionRequests()
            log.decide(wanted, now).also { if (it is PermissionRequestDecision.Ask) app.db.save(log.withRequest(it.request, now)) }
        }
    }

    override fun showToOwner(request: PermissionRequest, agentName: String) {
        val titles = request.abilities.mapNotNull { Abilities.find(it, app.features) }.map { app.getString(it.title) }
        BrokerNotifications.showPermissionRequest(app, request, agentName, titles)
        app.changed()
    }

    fun listOpen(): List<PermissionRequest> = app.db.getPermissionRequests().listOpen(app.clock.now())

    fun isWaitingFor(connectionId: String, ability: AbilityId): Boolean =
        listOpen().any { it.connectionId == connectionId && ability in it.abilities }

    fun saveAnswer(request: PermissionRequest, declined: Set<AbilityId>, agent: Connection) {
        val now = app.clock.now()
        val isAnswered = app.auditedWrites.transaction {
            val log = app.db.getPermissionRequests()
            val isOpen = log.listOpen(now).any { it.id == request.id }
            if (isOpen) {
                app.db.save(log.withAnswer(request.id, declined, now))
                declined.forEach {
                    val detail = AgentAuditDetail(agent.name, Abilities.getName(it, app.features)).toStored()
                    app.audit.record(AuditActor.OWNER, AuditAction.PERMS_REQUEST, detail, DECLINED)
                }
            }
            isOpen
        }
        if (isAnswered) BrokerNotifications.clearPermissionRequest(app, request.connectionId)
        app.changed()
    }

    fun deleteMet() {
        val now = app.clock.now()
        val met = app.auditedWrites.transaction {
            val before = app.db.getPermissionRequests()
            val after = before.withoutMet(now, ::canUse)
            if (after != before) app.db.save(after)
            before.requests - after.requests.toSet()
        }
        met.forEach { BrokerNotifications.clearPermissionRequest(app, it.connectionId) }
    }

    private companion object {
        const val DECLINED = "declined"
    }
}

private fun Db.getPermissionRequests(): PermissionRequestLog =
    PermissionRequestLog.parse(find(StoredKey.Fixed.PERMISSION_REQUESTS), BrokerLog::recordFailure)

private fun Db.save(log: PermissionRequestLog) = save(StoredKey.Fixed.PERMISSION_REQUESTS, log.toStored())

internal fun Db.deletePermissionRequests(connectionId: String) {
    val log = getPermissionRequests()
    val remaining = log.withoutConnection(connectionId)
    if (remaining != log) save(remaining)
}

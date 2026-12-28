package app.receptor.broker.agents

import app.receptor.broker.BrokerApp
import app.receptor.broker.notify.BrokerNotifications
import receptor.core.Clock
import receptor.core.auth.Connection
import receptor.core.notifications.WideAccess

class AccessCheckIns internal constructor(
    private val listAgents: () -> List<OwnerPermissions.Agent>,
    private val isPaused: (String) -> Boolean,
    private val findWideAccess: (String) -> WideAccess?,
    private val saveIfUnchanged: (connectionId: String, before: WideAccess?, after: WideAccess) -> Boolean,
    private val canShow: () -> Boolean,
    private val show: (OwnerPermissions.Agent, WideAccess) -> Unit,
    private val clear: (String) -> Unit,
    private val clock: Clock,
) {
    constructor(app: BrokerApp) : this(
        listAgents = { OwnerPermissions.listAgents(app) },
        isPaused = { app.access.isPaused() || app.agentPauses.isPaused(it) },
        findWideAccess = { app.prefs.findWideAccess(it) },
        saveIfUnchanged = { id, before, after -> app.prefs.saveWideAccessIfUnchanged(id, before, after) },
        canShow = { BrokerNotifications.canShowAccessCheckIn(app) },
        show = { agent, access -> BrokerNotifications.showAccessCheckIn(app, agent, access) },
        clear = { BrokerNotifications.clearAccessCheckIn(app, it) },
        clock = app.clock,
    )

    fun showDue() {
        listAgents().filter { it.record.settings.sendsUnaskedAfterReading && !isPaused(it.connection.id) }.forEach(::showIfDue)
    }

    fun keep(connectionId: String) {
        findWideAccess(connectionId)?.let { saveIfUnchanged(connectionId, it, it.toCheckedIn(clock.now())) }
        clear(connectionId)
    }

    fun endForDeletedConnection(connection: Connection) = clear(connection.id)

    private fun showIfDue(agent: OwnerPermissions.Agent) {
        val id = agent.connection.id
        val nowMs = clock.now()
        val access = findWideAccess(id)
        if (access == null) {
            saveIfUnchanged(id, null, WideAccess.buildWithUnknownStart(nowMs))
            return
        }
        if (!access.isCheckInDue(nowMs) || !canShow()) return
        if (saveIfUnchanged(id, access, access.toCheckedIn(nowMs))) show(agent, access)
    }
}

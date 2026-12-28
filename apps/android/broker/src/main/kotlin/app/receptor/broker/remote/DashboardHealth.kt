package app.receptor.broker.remote

import app.receptor.broker.BrokerApp
import receptor.core.Clock
import receptor.core.audit.AgentCalls
import receptor.core.audit.AuditEntry
import receptor.core.auth.Connection
import receptor.core.connection.ConnectionHealth
import receptor.core.connection.ConnectionHealthPage
import receptor.core.connection.SignInHealth
import receptor.core.policy.AgentRecord
import java.time.ZoneId

class DashboardHealth internal constructor(
    private val listConnections: () -> List<Connection>,
    private val findAgent: (String) -> AgentRecord?,
    private val isPaused: (String) -> Boolean,
    private val isSignedIn: (String) -> Boolean,
    private val findRefreshExpiresAt: (String) -> Long?,
    private val listCallsSince: (Long) -> List<AuditEntry>,
    private val clock: Clock,
    private val zone: () -> ZoneId,
) {
    constructor(app: BrokerApp) : this(
        listConnections = { app.auth.connections() },
        findAgent = app::findAgent,
        isPaused = { app.agentPauses.isPaused(it) },
        isSignedIn = { app.auth.isSignedIn(it) },
        findRefreshExpiresAt = { app.auth.findRefreshExpiresAt(it) },
        listCallsSince = { app.audit.listWithActionsSince(AgentCalls.ACTIONS, it) },
        clock = app.clock,
        zone = ZoneId::systemDefault,
    )

    fun getPage(): ConnectionHealthPage {
        val nowMs = clock.now()
        val dayStartMs = ConnectionHealthPage.toDayStartMs(nowMs, zone())
        val facts = listConnections().map { connection ->
            val signIn = SignInHealth.build(connection, isSignedIn(connection.id), findRefreshExpiresAt(connection.id), nowMs)
            ConnectionHealth.Facts(connection, findAgent(connection.id), isPaused(connection.id), signIn)
        }
        return ConnectionHealthPage.build(facts, listCallsSince(dayStartMs), dayStartMs)
    }
}

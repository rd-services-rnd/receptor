package app.receptor.broker.agents

import app.receptor.broker.BrokerApp
import receptor.core.auth.Connection

internal fun listSignedOutAgentIds(app: BrokerApp, connections: List<Connection>): Set<String> =
    connections.map { it.id }.filterNot(app.auth::isSignedIn).toSet()

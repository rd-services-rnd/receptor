package app.receptor.broker.ui.screens.agent

import app.receptor.broker.R
import receptor.core.auth.Connection
import receptor.core.connect.SignInCollection
import receptor.core.remote.ConnectionRef

internal fun listConnectingLines(connections: List<Connection>, ready: Set<ConnectionRef>?, nowMs: Long): Map<String, Int> =
    connections.filter { SignInCollection.wasNeverCollected(it, ready, nowMs) }.associate { connection ->
        val isWaiting = SignInCollection.decide(connection, ready, nowMs) == SignInCollection.WAITING
        connection.id to if (isWaiting) R.string.home_agent_connecting else R.string.home_agent_not_connected
    }

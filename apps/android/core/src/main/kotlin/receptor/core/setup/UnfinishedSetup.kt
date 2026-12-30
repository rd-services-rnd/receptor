package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectSignIns
import receptor.core.connect.FirstQuestion
import receptor.core.connection.findLastUsedAt
import receptor.core.remote.ConnectionRef

sealed interface UnfinishedSetup {
    data class Connect(val client: ConnectClient?) : UnfinishedSetup

    data class Ask(val question: FirstQuestion, val connection: Connection) : UnfinishedSetup {
        val client: ConnectClient get() = ConnectClient.fromClientName(connection.clientName)
    }

    companion object {
        fun isAnswered(connections: List<Connection>): Boolean = connections.any { it.findLastUsedAt() != null }

        fun find(question: FirstQuestion?, client: ConnectClient?, connections: List<Connection>, ready: Set<ConnectionRef> = emptySet()): UnfinishedSetup? = when {
            connections.isEmpty() -> if (question == null && client == null) null else Connect(client)
            question == null -> null
            else -> connections.singleOrNull()?.takeIf { it.findLastUsedAt() == null && ConnectSignIns.hasAgentCollected(it, ready) }?.let { Ask(question, it) }
        }
    }
}

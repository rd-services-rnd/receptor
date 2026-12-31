package receptor.core.setup

import kotlinx.serialization.Serializable
import receptor.core.auth.Connection
import receptor.core.connect.FirstQuestion
import receptor.core.connection.findLastUsedAt

@Serializable
data class WaitingQuestion(val connectionId: String, val question: FirstQuestion) {
    fun findConnection(connections: List<Connection>): Connection? = connections.find { it.id == connectionId && it.findLastUsedAt() == null }
}

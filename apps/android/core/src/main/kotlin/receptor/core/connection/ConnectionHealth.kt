package receptor.core.connection

import kotlinx.serialization.Serializable
import receptor.core.auth.Connection
import receptor.core.auth.hostedRef
import receptor.core.policy.AgentRecord

@Serializable
data class ConnectionHealth(
    val ref: String,
    val name: String,
    val client: String?,
    val mode: String?,
    val isPaused: Boolean,
    val createdMs: Long,
    val signedInMs: Long?,
    val lastGoodCallMs: Long?,
    val lastRefusal: ConnectionRefusal?,
    val signIn: SignInHealth,
    val callsToday: Int,
) {
    data class Facts(val connection: Connection, val agent: AgentRecord?, val isPaused: Boolean, val signIn: SignInHealth)

    companion object {
        fun build(facts: Facts, callsToday: Int): ConnectionHealth {
            val connection = facts.connection
            return ConnectionHealth(
                ref = connection.hostedRef(),
                name = connection.name,
                client = connection.clientName.takeIf { it.isNotBlank() && it != connection.clientId },
                mode = facts.agent?.view?.key,
                isPaused = facts.isPaused,
                createdMs = connection.createdAt,
                signedInMs = connection.signedInAt,
                lastGoodCallMs = connection.findLastUsedAt(),
                lastRefusal = null,
                signIn = facts.signIn,
                callsToday = callsToday,
            )
        }
    }
}

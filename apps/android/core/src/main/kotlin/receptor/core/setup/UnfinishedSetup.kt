package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.auth.SignInTargets
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.connect.SignInCollection
import receptor.core.connection.findLastUsedAt
import receptor.core.remote.ConnectionRef

sealed interface UnfinishedSetup {
    data class Connect(val client: ConnectClient?) : UnfinishedSetup

    data class Finish(val connection: Connection) : UnfinishedSetup

    data class TryAgain(val connection: Connection) : UnfinishedSetup {
        val client: ConnectClient get() = ConnectClient.fromClientName(connection.clientName)
    }

    data class Ask(val question: FirstQuestion, val connection: Connection) : UnfinishedSetup {
        val client: ConnectClient get() = ConnectClient.fromClientName(connection.clientName)
    }

    companion object {
        fun isAnswered(connections: List<Connection>): Boolean = connections.any { it.findLastUsedAt() != null }

        fun findToTell(collected: List<Connection>, unfinished: UnfinishedSetup?, isReceptorOpen: Boolean): Ask? =
            (unfinished as? Ask)?.takeIf { ask -> !isReceptorOpen && collected.any { it.id == ask.connection.id } }

        fun find(place: SetupPlace, isSetUp: Boolean, connections: List<Connection>, ready: Set<ConnectionRef>?, nowMs: Long): UnfinishedSetup? {
            val question = place.question
            val latest = connections.maxByOrNull(SignInTargets::toLastSignInMs)
            return when {
                latest == null -> if (place.attempt == null && isSetUp) null else Connect(place.client)
                question == null || isAnswered(connections) -> null
                else -> when (SignInCollection.decide(latest, ready, nowMs)) {
                    SignInCollection.WAITING -> Finish(latest)
                    SignInCollection.MISSED -> TryAgain(latest)
                    SignInCollection.COLLECTED, SignInCollection.UNREPORTED -> Ask(question, latest)
                }
            }
        }
    }
}

package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.connect.SignInCollection
import receptor.core.remote.ConnectionRef

sealed interface UnfinishedSetup {
    data class Connect(val client: ConnectClient?) : UnfinishedSetup

    data class TryAgain(val connection: Connection) : UnfinishedSetup {
        val client: ConnectClient get() = ConnectClient.fromClientName(connection.clientName)
    }

    data class Ask(val question: FirstQuestion, val connection: Connection) : UnfinishedSetup {
        val client: ConnectClient get() = ConnectClient.fromClientName(connection.clientName)
    }

    companion object {
        fun listBesideRequest(unfinished: List<UnfinishedSetup>, place: SetupPlace, askedBy: String?): List<UnfinishedSetup> =
            if (askedBy != null && place.attempt?.isAskedBy(askedBy) == true) unfinished.filterIsInstance<Ask>() else unfinished

        fun list(
            place: SetupPlace, isSetUp: Boolean, connections: List<Connection>, ready: Set<ConnectionRef>?, isLinkOnline: Boolean, nowMs: Long,
        ): List<UnfinishedSetup> {
            fun decide(connection: Connection, question: FirstQuestion?): UnfinishedSetup? {
                val isBeingSetUp = place.attempt?.isFor(connection) == true
                val collection = if (isBeingSetUp) SetupSignIn.decide(connection, ready, isLinkOnline, nowMs) else SignInCollection.decide(connection, ready, nowMs)
                return when (collection) {
                    SignInCollection.WAITING -> Connect(place.client ?: ConnectClient.fromClientName(connection.clientName)).takeIf { isBeingSetUp }
                    SignInCollection.MISSED -> TryAgain(connection)
                    SignInCollection.COLLECTED, SignInCollection.UNREPORTED -> question?.let { Ask(it, connection) }
                }
            }
            val signedIn = place.attempt?.findSignedIn(connections)
            val waiting = (signedIn?.let(place::finishing) ?: place).waitingQuestion
            val isNeverStarted = place.attempt == null && connections.isEmpty() && !isSetUp
            return setOfNotNull(
                Connect(place.client).takeIf { isNeverStarted || place.attempt != null && signedIn == null },
                signedIn?.let { decide(it, question = null) },
                waiting?.findConnection(connections)?.let { decide(it, waiting.question) },
            ).toList()
        }
    }
}

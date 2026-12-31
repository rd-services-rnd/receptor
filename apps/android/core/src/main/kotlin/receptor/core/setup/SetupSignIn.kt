package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind
import receptor.core.connect.ConnectClient
import receptor.core.connect.SignInCollection
import receptor.core.connect.SignInPlace
import receptor.core.remote.ConnectionRef

data class SetupSignIn(val connection: Connection, val collection: SignInCollection) {
    val client: ConnectClient get() = ConnectClient.fromClientName(connection.clientName)

    fun findPlace(attempt: SetupAttempt): SignInPlace =
        if (attempt.client == client) SignInPlace.find(client, attempt.isMovedToComputer || !client.opensOnPhone) else SignInPlace.UNKNOWN

    companion object {
        fun find(attempt: SetupAttempt, connections: List<Connection>, ready: Set<ConnectionRef>?, isLinkOnline: Boolean, nowMs: Long): SetupSignIn? {
            val connection = attempt.findSignedIn(connections.filter { it.kind == ConnectionKind.OAuth }) ?: return null
            return SetupSignIn(connection, decide(connection, ready, isLinkOnline, nowMs))
        }

        internal fun decide(connection: Connection, ready: Set<ConnectionRef>?, isLinkOnline: Boolean, nowMs: Long): SignInCollection =
            SignInCollection.decide(connection, ready, nowMs).let { if (it == SignInCollection.UNREPORTED && !isLinkOnline) SignInCollection.WAITING else it }
    }
}

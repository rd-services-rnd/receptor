package receptor.core.auth

import receptor.core.connect.ConnectClient

object SignInTargets {
    fun resolve(pending: PendingAuthorization, connections: List<Connection>, ref: String?): Connection? {
        val matches = connections.filter {
            it.kind == ConnectionKind.OAuth && it.clientId == pending.clientId && it.path == pending.path
        }
        return matches.firstOrNull { it.id == ref || it.hostedRef() == ref } ?: matches.firstOrNull()
    }

    private val MOST_RECENT_FIRST = compareByDescending(::toLastSignInMs).thenByDescending { it.lastUsedAt }

    fun list(clientName: String, connections: List<Connection>, isSignedIn: (String) -> Boolean): List<Connection> =
        connections.filter { isReplaceable(clientName, it, isSignedIn) }.sortedWith(MOST_RECENT_FIRST)

    fun isReplaceable(clientName: String, connection: Connection, isSignedIn: (String) -> Boolean): Boolean =
        connection.kind == ConnectionKind.OAuth && isSameApp(clientName, connection.clientName) && !isSignedIn(connection.id)

    fun toLastSignInMs(connection: Connection): Long = connection.signedInAt ?: connection.createdAt

    private fun isSameApp(clientName: String, otherClientName: String): Boolean {
        val client = ConnectClient.fromClientName(clientName)
        if (client == ConnectClient.OTHER) return clientName.equals(otherClientName, ignoreCase = true)
        return ConnectClient.fromClientName(otherClientName) == client
    }
}

fun Connection.hostedRef(): String =
    if (path == SignInPath.ReceptorAddress) receptor.core.sha256Hex(grant).take(32) else id

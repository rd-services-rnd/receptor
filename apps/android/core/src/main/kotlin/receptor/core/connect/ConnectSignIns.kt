package receptor.core.connect

import receptor.core.auth.Connection
import receptor.core.auth.ConnectionKind
import receptor.core.sha256Hex

object ConnectSignIns {
    fun buildGrantStamps(connections: List<Connection>): Map<String, String> =
        connections.associate { it.id to toGrantStamp(it) }

    fun findSignedInSince(
        grantStamps: Map<String, String>,
        connections: List<Connection>,
        step: ConnectStep,
        isSignedIn: (Connection) -> Boolean,
    ): Connection? = connections.lastOrNull {
        grantStamps[it.id] != toGrantStamp(it) && hasFinishedSignIn(it) && step.isAwaitingSignInFrom(it.path) && isSignedIn(it)
    }

    private fun hasFinishedSignIn(connection: Connection): Boolean =
        connection.kind == ConnectionKind.OAuth && connection.signedInAt != null

    private fun toGrantStamp(connection: Connection): String = sha256Hex(connection.grant)
}

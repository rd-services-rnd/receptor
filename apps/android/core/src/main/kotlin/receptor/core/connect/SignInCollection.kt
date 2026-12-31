package receptor.core.connect

import receptor.core.auth.AuthServer
import receptor.core.auth.Connection
import receptor.core.auth.OAuthStore
import receptor.core.auth.SignInPath
import receptor.core.auth.SignInTargets
import receptor.core.auth.hostedRef
import receptor.core.remote.ConnectionRef

enum class SignInCollection {
    COLLECTED,
    WAITING,
    MISSED,
    UNREPORTED,
    ;

    companion object {
        const val LIMIT_MS = AuthServer.APPROVAL_TIMEOUT_MS

        fun decide(connection: Connection, ready: Set<ConnectionRef>?, nowMs: Long): SignInCollection {
            val signedInMs = SignInTargets.toLastSignInMs(connection)
            return when {
                isCollected(connection) -> COLLECTED
                ready == null && connection.path == SignInPath.ReceptorAddress -> UNREPORTED
                ready != null && isReady(connection, ready) -> COLLECTED
                nowMs - signedInMs < LIMIT_MS -> WAITING
                else -> MISSED
            }
        }

        fun isCollected(connection: Connection): Boolean = when (connection.path) {
            SignInPath.Unknown -> true
            SignInPath.ReceptorAddress -> maxOf(connection.lastUsedAt, connection.collectedAt ?: 0) > SignInTargets.toLastSignInMs(connection)
            SignInPath.ThisPhone, SignInPath.WebAddress, is SignInPath.Tailnet -> connection.signedInAt != null || connection.lastUsedAt > connection.createdAt
        }

        fun hasEverCollected(connection: Connection): Boolean =
            connection.path != SignInPath.ReceptorAddress || connection.collectedAt != null || connection.lastUsedAt > connection.createdAt

        fun wasNeverCollected(connection: Connection, ready: Set<ConnectionRef>?, nowMs: Long): Boolean =
            !hasEverCollected(connection) && decide(connection, ready, nowMs) in setOf(WAITING, MISSED)

        fun record(ready: Set<ConnectionRef>, store: OAuthStore, nowMs: Long): List<Connection> {
            val collected = store.connections().filter { isReady(it, ready) }
            collected.filterNot(::isCollected).forEach { store.markCollected(it.id, nowMs) }
            return collected.filterNot(::hasEverCollected)
        }

        fun recordUse(connectionId: String, store: OAuthStore, nowMs: Long): Connection? {
            val connection = store.connection(connectionId) ?: return null
            if (nowMs > connection.lastUsedAt) store.touchConnection(connectionId, nowMs)
            return connection.takeUnless(::hasEverCollected)
        }

        private fun isReady(connection: Connection, ready: Set<ConnectionRef>): Boolean = ready.any { it.value == connection.hostedRef() }
    }
}

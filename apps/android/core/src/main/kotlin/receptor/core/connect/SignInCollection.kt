package receptor.core.connect

import receptor.core.auth.AuthServer
import receptor.core.auth.Connection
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
        const val LIMIT_MS = AuthServer.APPROVAL_TIMEOUT_MS + AuthServer.CODE_TTL_MS

        fun decide(connection: Connection, ready: Set<ConnectionRef>?, nowMs: Long): SignInCollection {
            val signedInMs = SignInTargets.toLastSignInMs(connection)
            return when {
                connection.path != SignInPath.ReceptorAddress || connection.lastUsedAt > signedInMs -> COLLECTED
                ready == null -> UNREPORTED
                ready.any { it.value == connection.hostedRef() } -> COLLECTED
                nowMs - signedInMs < LIMIT_MS -> WAITING
                else -> MISSED
            }
        }
    }
}

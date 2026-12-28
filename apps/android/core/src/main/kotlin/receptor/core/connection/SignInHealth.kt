package receptor.core.connection

import kotlinx.serialization.Serializable
import receptor.core.auth.AuthServer
import receptor.core.auth.Connection

@Serializable
data class SignInHealth(
    val state: SignInState,
    val reason: PhoneRefusal?,
    val refreshExpiresMs: Long?,
    val lastRefreshMs: Long?,
) {
    companion object {
        const val ENDS_SOON_DAYS = 3
        private const val ENDS_SOON_MS = ENDS_SOON_DAYS * 24 * 3600_000L

        fun build(connection: Connection, isSignedIn: Boolean, refreshExpiresMs: Long?, nowMs: Long): SignInHealth {
            if (!isSignedIn) return SignInHealth(SignInState.SIGNED_OUT, findSignedOutReason(connection), refreshExpiresMs = null, lastRefreshMs = null)
            val endsSoon = refreshExpiresMs != null && refreshExpiresMs - nowMs <= ENDS_SOON_MS
            val state = if (endsSoon) SignInState.ENDS_SOON else SignInState.VALID
            return SignInHealth(state, reason = null, refreshExpiresMs, findRefreshedAtMs(connection, refreshExpiresMs))
        }

        private fun findSignedOutReason(connection: Connection): PhoneRefusal =
            if (connection.signedInAt == null) PhoneRefusal.SIGNIN_UNFINISHED else PhoneRefusal.SIGNED_OUT_IDLE

        private fun findRefreshedAtMs(connection: Connection, refreshExpiresMs: Long?): Long? {
            val issuedAtMs = (refreshExpiresMs ?: return null) - AuthServer.REFRESH_TTL_MS
            val signedInMs = connection.signedInAt ?: return null
            return issuedAtMs.takeIf { it > signedInMs }
        }
    }
}

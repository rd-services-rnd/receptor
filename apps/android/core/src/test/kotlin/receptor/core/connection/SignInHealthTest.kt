package receptor.core.connection

import receptor.core.auth.AuthServer
import receptor.core.auth.Connection
import kotlin.test.Test
import kotlin.test.assertEquals

class SignInHealthTest {
    private val createdMs = 1_000_000L
    private val dayMs = 24 * 3600_000L
    private fun connection(lastUsedAt: Long = createdMs, signedInAt: Long? = null) =
        Connection("abcd2345", "rc_client", "Claude", "https://claude.ai/cb", "rg_grant", createdMs, lastUsedAt, signedInAt)

    @Test fun `an agent that never finished signing in is signed out with the unfinished reason`() {
        assertEquals(
            SignInHealth(SignInState.SIGNED_OUT, PhoneRefusal.SIGNIN_UNFINISHED, refreshExpiresMs = null, lastRefreshMs = null),
            SignInHealth.build(connection(), isSignedIn = false, refreshExpiresMs = null, nowMs = createdMs + dayMs),
        )
    }

    @Test fun `an agent that finished signing in and later expired is signed out as idle even with no tool calls`() {
        assertEquals(
            SignInHealth(SignInState.SIGNED_OUT, PhoneRefusal.SIGNED_OUT_IDLE, refreshExpiresMs = null, lastRefreshMs = null),
            SignInHealth.build(connection(signedInAt = createdMs + 5_000), isSignedIn = false, refreshExpiresMs = null, nowMs = createdMs + 40 * dayMs),
        )
    }

    @Test fun `a signed-out agent shows no expiry even when one is passed`() {
        assertEquals(null, SignInHealth.build(connection(), isSignedIn = false, refreshExpiresMs = createdMs + dayMs, nowMs = createdMs).refreshExpiresMs)
    }

    @Test fun `an agent whose code still waits is valid with no expiry or refresh`() {
        assertEquals(
            SignInHealth(SignInState.VALID, reason = null, refreshExpiresMs = null, lastRefreshMs = null),
            SignInHealth.build(connection(), isSignedIn = true, refreshExpiresMs = null, nowMs = createdMs + 1_000),
        )
    }

    @Test fun `a sign-in ends soon from three days before its refresh token expires`() {
        val expiresMs = createdMs + 30 * dayMs
        assertEquals(SignInState.VALID, SignInHealth.build(connection(signedInAt = createdMs), true, expiresMs, nowMs = expiresMs - 3 * dayMs - 1).state)
        assertEquals(SignInState.ENDS_SOON, SignInHealth.build(connection(signedInAt = createdMs), true, expiresMs, nowMs = expiresMs - 3 * dayMs).state)
        assertEquals(SignInState.ENDS_SOON, SignInHealth.build(connection(signedInAt = createdMs), true, expiresMs, nowMs = expiresMs).state)
    }

    @Test fun `the tokens from the first sign-in are not counted as a refresh`() {
        val firstExchangeMs = createdMs + 5_000
        val health = SignInHealth.build(connection(signedInAt = firstExchangeMs), true, firstExchangeMs + AuthServer.REFRESH_TTL_MS, nowMs = firstExchangeMs)
        assertEquals(null, health.lastRefreshMs)
        assertEquals(firstExchangeMs + AuthServer.REFRESH_TTL_MS, health.refreshExpiresMs)
    }

    @Test fun `a refresh after the first sign-in is reported at the time its token was issued`() {
        val firstExchangeMs = createdMs + 5_000
        val refreshedMs = firstExchangeMs + 1
        val health = SignInHealth.build(connection(signedInAt = firstExchangeMs), true, refreshedMs + AuthServer.REFRESH_TTL_MS, nowMs = refreshedMs)
        assertEquals(refreshedMs, health.lastRefreshMs)
    }
}

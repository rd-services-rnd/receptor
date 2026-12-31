package receptor.core.gateway

import receptor.core.connection.HostedKind
import receptor.core.wire.RuntimeHeartbeat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GatewayProgressTest {
    private val gateway = HostedKind.Gateway("https://mcp.example.test")
    private val granted = GatewaySignIn.Confirming(
        GatewayGrant.parse("user_owner1.${"c".repeat(64)}")!!,
        "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
        GatewayAccount.parse("owner@example.com")!!,
        1_000L,
        1_000L,
    ).toGranted()

    private fun decide(
        hostedKind: HostedKind = gateway,
        hostedState: String = RuntimeHeartbeat.HOSTED_OFF,
        hostedError: String? = null,
        signIn: GatewaySignIn = granted,
        isGivingUp: Boolean = false,
        isPaused: Boolean = false,
        isShellStartFailed: Boolean = false,
        isShellStopped: Boolean = false,
    ) = GatewayProgress.decide(hostedKind, hostedState, hostedError, signIn, isGivingUp, isPaused, isShellStartFailed, isShellStopped)

    @Test fun `giving up an asleep address shows giving up instead of ready`() {
        assertEquals(GatewayProgress.GivingUp, decide(hostedState = RuntimeHeartbeat.HOSTED_ASLEEP, isGivingUp = true))
        assertEquals(GatewayProgress.Ready, decide(hostedState = RuntimeHeartbeat.HOSTED_ASLEEP, isGivingUp = false))
    }

    @Test fun `an address the relay says no account owns shows not linked instead of ready`() {
        assertEquals(GatewayProgress.NotLinked, decide(hostedState = RuntimeHeartbeat.HOSTED_NOT_LINKED))
        assertEquals(GatewayProgress.NotLinked, decide(hostedState = RuntimeHeartbeat.HOSTED_NOT_LINKED, signIn = GatewaySignIn.None))
        assertEquals(GatewayProgress.GivingUp, decide(hostedState = RuntimeHeartbeat.HOSTED_NOT_LINKED, isGivingUp = true))
    }

    @Test fun `a paused, start-failed or stopped connection does not spin getting address`() {
        assertEquals(GatewayProgress.Paused, decide(isPaused = true))
        assertEquals(GatewayProgress.ShellStartFailed, decide(isShellStartFailed = true))
        assertEquals(GatewayProgress.ShellStopped, decide(isShellStopped = true))
    }

    @Test fun `a granted sign-in while off and healthy shows getting address`() {
        assertEquals(GatewayProgress.GettingAddress, decide(hostedState = RuntimeHeartbeat.HOSTED_OFF, signIn = granted))
        assertEquals(GatewayProgress.Off, decide(hostedState = RuntimeHeartbeat.HOSTED_OFF, signIn = GatewaySignIn.None))
        assertEquals(GatewayProgress.GivenUp, decide(hostedState = RuntimeHeartbeat.HOSTED_GIVEN_UP, signIn = GatewaySignIn.None))
        assertEquals(GatewayProgress.Failed("boom"), decide(hostedState = RuntimeHeartbeat.HOSTED_FAILED, hostedError = "boom"))
        assertEquals(GatewayProgress.Hidden, decide(hostedKind = HostedKind.Off))
    }

    @Test fun `the connection is marked stopped when starting report fails or after waiting past the grace period without a fresh answer`() {
        assertTrue(GatewayProgress.isShellStopped(heardAgoMs = null, waitedMs = 0L, isReportStartFailed = true))
        assertFalse(GatewayProgress.isShellStopped(heardAgoMs = null, waitedMs = GatewayProgress.SHELL_WAIT_GRACE_MS - 1, isReportStartFailed = false))
        assertTrue(GatewayProgress.isShellStopped(heardAgoMs = null, waitedMs = GatewayProgress.SHELL_WAIT_GRACE_MS, isReportStartFailed = false))
        assertFalse(GatewayProgress.isShellStopped(heardAgoMs = 2_000L, waitedMs = 60_000L, isReportStartFailed = false))
        assertTrue(GatewayProgress.isShellStopped(heardAgoMs = GatewayProgress.SHELL_WAIT_GRACE_MS, waitedMs = GatewayProgress.SHELL_WAIT_GRACE_MS, isReportStartFailed = false))
    }
}

package receptor.core.gateway

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

class SignInConfirmationCheckTest {
    private val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
    private val grant = assertNotNull(GatewayGrant.parse("user_owner1.${"c".repeat(64)}"))
    private val account = assertNotNull(GatewayAccount.parse("owner@example.com"))
    private val startedAtMs = 1_000_000L
    private val shown = GatewaySignIn.Confirming(grant, verifier, account, startedAtMs, startedAtMs)

    private fun check(
        shown: GatewaySignIn.Confirming = this.shown,
        stored: GatewaySignIn = shown,
        nowMs: Long = startedAtMs,
        isPaused: Boolean = false,
    ) = SignInConfirmationCheck.check(stored, shown, nowMs, isPaused)

    private fun refusal(verdict: SignInConfirmationCheck.Verdict) = assertIs<SignInConfirmationCheck.Verdict.Refuse>(verdict).refusal

    @Test fun `the confirmation the owner was shown, still within the window, grants its own grant and verifier`() {
        assertEquals(SignInConfirmationCheck.Verdict.Grant(GatewaySignIn.Granted(grant, verifier)), check())
        assertIs<SignInConfirmationCheck.Verdict.Grant>(check(nowMs = startedAtMs + GatewaySignIn.CONFIRM_WINDOW_MS - 1))
    }

    @Test fun `a confirmation whose link arrived a window ago or longer is refused and its sign-in dropped`() {
        for (nowMs in listOf(startedAtMs + GatewaySignIn.CONFIRM_WINDOW_MS, startedAtMs + 10 * GatewaySignIn.CONFIRM_WINDOW_MS, startedAtMs - 1)) {
            val refused = refusal(check(nowMs = nowMs))
            assertEquals(SignInConfirmationCheck.Refusal.WINDOW_PASSED, refused, nowMs.toString())
            assertEquals(true, refused.dropsSignIn)
        }
    }

    @Test fun `a paused phone refuses, and keeps the confirmation waiting`() {
        val refused = refusal(check(isPaused = true))
        assertEquals(SignInConfirmationCheck.Refusal.PAUSED, refused)
        assertEquals(false, refused.dropsSignIn)
        assertEquals(SignInConfirmationCheck.Refusal.PAUSED, refusal(check(isPaused = true, nowMs = startedAtMs + GatewaySignIn.CONFIRM_WINDOW_MS)))
    }

    @Test fun `only the stored confirmation that was shown is granted`() {
        val otherGrant = assertNotNull(GatewayGrant.parse("user_owner1.${"d".repeat(64)}"))
        val otherAccount = assertNotNull(GatewayAccount.parse("attacker@example.com"))
        val replaced = listOf(
            GatewaySignIn.Confirming(otherGrant, verifier, account, startedAtMs, startedAtMs),
            GatewaySignIn.Confirming(grant, verifier, otherAccount, startedAtMs, startedAtMs),
            GatewaySignIn.Confirming(grant, verifier, account, startedAtMs + 1, startedAtMs),
            GatewaySignIn.Confirming(grant, "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", account, startedAtMs, startedAtMs),
        )
        for (stored in replaced) {
            val refused = refusal(check(stored = stored))
            assertEquals(SignInConfirmationCheck.Refusal.NOT_THE_ONE_SHOWN, refused, stored.toString())
            assertEquals(false, refused.dropsSignIn)
        }
    }

    @Test fun `nothing waiting, a started sign-in or a granted one refuses a confirmation that was shown`() {
        for (stored in listOf(GatewaySignIn.None, GatewaySignIn.start(verifier, startedAtMs), GatewaySignIn.Granted(grant, verifier))) {
            assertEquals(SignInConfirmationCheck.Refusal.NOT_THE_ONE_SHOWN, refusal(check(stored = stored)), stored.toString())
        }
    }

    @Test fun `each refusal has its own stable log line that names no account, grant or verifier`() {
        val lines = SignInConfirmationCheck.Refusal.entries.map { it.logEvent }
        assertEquals(lines.size, lines.toSet().size)
        for (line in lines) {
            assertEquals(true, line.startsWith("Gateway sign-in confirmation refused: "), line)
            for (secret in listOf(account.value, grant.value, verifier)) assertEquals(false, secret in line, line)
        }
    }
}

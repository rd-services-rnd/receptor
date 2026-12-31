package receptor.core.remote

import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayEnrolLink
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import java.security.KeyPair
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

class EnrolLinkCheckTest {
    private val relay = P256TestSigner.newKeyPair()
    private val key = RelayNarrowKey.parse(P256TestSigner.toBuiltInText(relay))
    private val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
    private val otherVerifier = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
    private val grant = assertNotNull(GatewayGrant.parse(RelayEnrolTestVector.GRANT))
    private val otherGrant = assertNotNull(GatewayGrant.parse("user_owner1.${"d".repeat(64)}"))
    private val account = assertNotNull(GatewayAccount.parse(RelayEnrolTestVector.ACCOUNT))
    private val otherAccount = assertNotNull(GatewayAccount.parse("attacker@example.com"))
    private val startedAtMs = 1_000_000L
    private val started = GatewaySignIn.start(verifier, startedAtMs)

    private fun signed(pair: KeyPair = relay, verifier: String = this.verifier, grant: GatewayGrant = this.grant, account: GatewayAccount = this.account) =
        P256TestSigner.signEnrol(pair, GatewaySignIn.buildChallenge(verifier), grant, account)

    private fun link(signature: ByteArray = signed(), grant: GatewayGrant = this.grant, account: GatewayAccount = this.account) = GatewayEnrolLink(grant, account, signature)

    private fun check(
        link: GatewayEnrolLink = link(),
        signIn: GatewaySignIn = started,
        nowMs: Long = startedAtMs,
        key: RelayNarrowKey = this.key,
    ) = EnrolLinkCheck.check(signIn, link, nowMs, key)

    private fun refusal(verdict: EnrolLinkCheck.Verdict) = assertIs<EnrolLinkCheck.Verdict.Refuse>(verdict).refusal

    @Test fun `a link the relay signed for this phone's own challenge asks the owner to confirm the account`() {
        assertEquals(EnrolLinkCheck.Verdict.Confirm(GatewaySignIn.Confirming(grant, verifier, account, startedAtMs, receivedAtMs = startedAtMs)), check())
    }

    @Test fun `the confirmation keeps the sign-in's verifier, never one from the link`() {
        val confirming = assertIs<EnrolLinkCheck.Verdict.Confirm>(check()).confirming
        assertEquals(verifier, confirming.verifier)
        assertEquals(GatewaySignIn.Granted(grant, verifier), confirming.toGranted())
    }

    @Test fun `only a sign-in started within the window is checked`() {
        assertIs<EnrolLinkCheck.Verdict.Confirm>(check(nowMs = startedAtMs + GatewaySignIn.SIGN_IN_WINDOW_MS - 1))
        for (nowMs in listOf(startedAtMs + GatewaySignIn.SIGN_IN_WINDOW_MS, startedAtMs - 1)) {
            assertEquals(EnrolLinkCheck.Refusal.NO_SIGN_IN_WITHIN_WINDOW, refusal(check(nowMs = nowMs)), nowMs.toString())
        }
    }

    @Test fun `the confirmation keeps the time its sign-in started, so waiting does not extend the window`() {
        val confirming = assertIs<EnrolLinkCheck.Verdict.Confirm>(check(nowMs = startedAtMs + 60_000L)).confirming
        assertEquals(startedAtMs, confirming.startedAtMs)
        assertEquals(startedAtMs + 60_000L, confirming.receivedAtMs)
    }

    @Test fun `no sign-in or one already granted refuses the link as no sign-in started`() {
        for (signIn in listOf(GatewaySignIn.None, GatewaySignIn.Granted(grant, verifier))) {
            assertEquals(EnrolLinkCheck.Refusal.NO_SIGN_IN_WITHIN_WINDOW, refusal(check(signIn = signIn)), signIn.toString())
        }
    }

    @Test fun `a link that arrives while a confirmation is waiting is refused as such, and an expired confirmation is no sign-in`() {
        val waiting = GatewaySignIn.Confirming(grant, verifier, account, startedAtMs, receivedAtMs = startedAtMs)
        assertEquals(EnrolLinkCheck.Refusal.CONFIRMATION_ALREADY_WAITING, refusal(check(signIn = waiting)))
        assertEquals(EnrolLinkCheck.Refusal.CONFIRMATION_ALREADY_WAITING, refusal(check(signIn = waiting, nowMs = waiting.endsAtMs - 1)))
        assertEquals(EnrolLinkCheck.Refusal.NO_SIGN_IN_WITHIN_WINDOW, refusal(check(signIn = waiting, nowMs = waiting.endsAtMs)))
    }

    @Test fun `a signature made for another account, grant or challenge is refused`() {
        val moved = listOf(
            link(signed(account = otherAccount)),
            link(signed(grant = otherGrant)),
            link(signed(verifier = otherVerifier)),
            link(signed(), account = otherAccount),
            link(signed(), grant = otherGrant),
        )
        for (candidate in moved) assertEquals(EnrolLinkCheck.Refusal.BAD_SIGNATURE, refusal(check(candidate)))
    }

    @Test fun `a signature made for the account's other sign-in cannot be replayed on this one`() {
        val forOtherSignIn = link(signed(verifier = otherVerifier))
        assertEquals(EnrolLinkCheck.Refusal.BAD_SIGNATURE, refusal(check(forOtherSignIn)))
        assertIs<EnrolLinkCheck.Verdict.Confirm>(check(forOtherSignIn, signIn = GatewaySignIn.start(otherVerifier, startedAtMs)))
    }

    @Test fun `a signature from another key, a damaged one, a zero one or a high-S one is refused`() {
        val good = signed()
        val damaged = good.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val others = listOf(signed(pair = P256TestSigner.newKeyPair()), damaged, ByteArray(64), P256TestSigner.toHighS(good), good.copyOf(63), good + 0)
        for (signature in others) assertEquals(EnrolLinkCheck.Refusal.BAD_SIGNATURE, refusal(check(link(signature))))
    }

    @Test fun `with no key built in, or one that can't be read, nothing is confirmed`() {
        assertEquals(EnrolLinkCheck.Refusal.NO_KEY_BUILT_IN, refusal(check(key = RelayNarrowKey.parse(""))))
        assertEquals(EnrolLinkCheck.Refusal.KEY_UNREADABLE, refusal(check(key = RelayNarrowKey.Unreadable)))
        assertEquals(EnrolLinkCheck.Refusal.NO_VERIFIER, refusal(check(key = RelayNarrowKey.NoVerifier)))
    }

    @Test fun `each refusal has its own stable log line that names no account, grant or verifier`() {
        val lines = EnrolLinkCheck.Refusal.entries.map { it.logEvent }
        assertEquals(lines.size, lines.toSet().size)
        for (line in lines) {
            assertEquals(true, line.startsWith("Gateway sign-in link refused: "), line)
            for (secret in listOf(account.value, grant.value, verifier)) assertEquals(false, secret in line, line)
        }
    }
}

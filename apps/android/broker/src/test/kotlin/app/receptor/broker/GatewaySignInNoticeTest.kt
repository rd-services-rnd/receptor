package app.receptor.broker

import app.receptor.broker.remote.GatewaySignInNotice
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import receptor.core.gateway.SignInConfirmationCheck
import receptor.core.remote.EnrolLinkCheck
import kotlin.test.Test
import kotlin.test.assertEquals

class GatewaySignInNoticeTest {
    private val started = GatewaySignIn.start("v".repeat(43), 1000L)
    private val confirming = GatewaySignIn.Confirming(
        checkNotNull(GatewayGrant.parse("grant." + "0".repeat(64))), started.verifier,
        checkNotNull(GatewayAccount.parse("test@example.com")), started.startedAtMs, receivedAtMs = started.startedAtMs,
    )
    private val deadline = started.startedAtMs + GatewaySignIn.SIGN_IN_WINDOW_MS
    private val refused = "That sign-in couldn't be used. Sign in again."
    private val expired = "That sign-in took too long. Sign in again."

    @Test fun onlyAnElapsedWindowGetsTheTimeoutMessage() {
        val reason = EnrolLinkCheck.Refusal.NO_SIGN_IN_WITHIN_WINDOW
        for (state in listOf(started, confirming)) {
            assertEquals(expired, StringsXml.getText(GatewaySignInNotice.link(reason, state, deadline)))
            assertEquals(expired, StringsXml.getText(GatewaySignInNotice.link(reason, state, deadline * 7)))
            assertEquals(refused, StringsXml.getText(GatewaySignInNotice.link(reason, state, started.startedAtMs - 1)))
        }
        for (state in listOf(GatewaySignIn.None, confirming.toGranted())) {
            assertEquals(refused, StringsXml.getText(GatewaySignInNotice.link(reason, state, deadline)))
        }
        for (other in EnrolLinkCheck.Refusal.entries - reason) {
            assertEquals(refused, StringsXml.getText(GatewaySignInNotice.link(other, started, deadline)))
        }
    }

    @Test fun aConfirmationLeftTooLongSaysSoWithoutBeingAnswered() {
        assertEquals(null, GatewaySignInNotice.findExpired(confirming, confirming.endsAtMs - 1))
        assertEquals(expired, GatewaySignInNotice.findExpired(confirming, confirming.endsAtMs)?.let(StringsXml::getText))
        for (other in listOf(GatewaySignIn.None, started, confirming.toGranted())) assertEquals(null, GatewaySignInNotice.findExpired(other, deadline))
    }

    @Test fun confirmationDistinguishesTimeoutFromClockRollback() {
        val reason = SignInConfirmationCheck.Refusal.WINDOW_PASSED
        assertEquals(expired, StringsXml.getText(GatewaySignInNotice.confirmation(reason, confirming, confirming.endsAtMs)))
        assertEquals(refused, StringsXml.getText(GatewaySignInNotice.confirmation(reason, confirming, started.startedAtMs - 1)))
    }
}

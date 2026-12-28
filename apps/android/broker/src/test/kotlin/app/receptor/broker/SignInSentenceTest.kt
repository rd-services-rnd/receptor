package app.receptor.broker

import app.receptor.broker.activity.toSignInSentence
import receptor.core.audit.SignInDetail
import receptor.core.policy.AgentMode
import receptor.core.policy.ModeText
import receptor.core.policy.ModeView
import kotlin.test.Test
import kotlin.test.assertEquals

class SignInSentenceTest {
    @Test
    fun aWrongNumberPickSaysTheNumberDidNotMatch() {
        assertEquals(R.string.feed_didnt_connect_number_mismatch, toSignInSentence("declined (number did not match)"))
    }

    @Test
    fun eachOutcomeHasItsSentence() {
        val cases = mapOf(
            "requested" to R.string.feed_sign_in_requested,
            "approved" to R.string.feed_connected_as,
            "no answer" to R.string.feed_didnt_answer_sign_in,
            "declined" to R.string.feed_didnt_connect,
            "declined (no valid fingerprint)" to R.string.feed_didnt_connect,
            "denied" to R.string.feed_didnt_connect,
        )
        cases.forEach { (outcome, want) -> assertEquals(want, toSignInSentence(outcome), outcome) }
    }

    @Test
    fun aConnectionSaysTheModeItWasGiven() {
        val detail = SignInDetail.build("Claude", "c1", ModeView.Named(AgentMode.CAREFUL))
        assertEquals("Claude (c1) mode=careful", detail)
        assertEquals("Connected Claude as Careful", toConnectedSentence(detail))
    }

    @Test
    fun aReconnectedCustomAgentSaysItIsCustom() {
        val detail = SignInDetail.build("Work Claude", "c1", ModeView.Custom(sameAs = AgentMode.CAREFUL))
        assertEquals("Connected Work Claude as Custom", toConnectedSentence(detail))
    }

    private fun toConnectedSentence(detail: String): String =
        StringsXml.getText(toSignInSentence("approved")).format(SignInDetail.toAgentName(detail), ModeText.toTitle(SignInDetail.findMode(detail)!!))
}

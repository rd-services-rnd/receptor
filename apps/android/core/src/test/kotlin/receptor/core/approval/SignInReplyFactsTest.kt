package receptor.core.approval

import receptor.core.auth.SignInAnswer
import receptor.core.auth.SignInOutcome
import kotlin.test.Test
import kotlin.test.assertEquals

class SignInReplyFactsTest {
    @Test fun `a timed out sign-in request is classified as no answer`() {
        val outcome = SignInReplyFacts(
            isConnected = false,
            answer = SignInAnswer.Declined,
            isAnsweredByOwner = false,
            isTimedOut = true,
        ).toOutcome()
        assertEquals(SignInOutcome.NO_ANSWER, outcome)
    }

    @Test fun `an unanswered sign-in request that was not answered by the owner is no answer`() {
        val outcome = SignInReplyFacts(
            isConnected = false,
            answer = SignInAnswer.Declined,
            isAnsweredByOwner = false,
            isTimedOut = false,
        ).toOutcome()
        assertEquals(SignInOutcome.NO_ANSWER, outcome)
    }

    @Test fun `an owner declined sign-in request is declined`() {
        val outcome = SignInReplyFacts(
            isConnected = false,
            answer = SignInAnswer.Declined,
            isAnsweredByOwner = true,
            isTimedOut = false,
        ).toOutcome()
        assertEquals(SignInOutcome.DECLINED, outcome)
    }

    @Test fun `a connected sign-in request is approved`() {
        val outcome = SignInReplyFacts(
            isConnected = true,
            answer = SignInAnswer.Approved,
            isAnsweredByOwner = true,
            isTimedOut = false,
        ).toOutcome()
        assertEquals(SignInOutcome.APPROVED, outcome)
    }

    @Test fun `a wrong number is number mismatch`() {
        val outcome = SignInReplyFacts(
            isConnected = false,
            answer = SignInAnswer.WrongNumber,
            isAnsweredByOwner = true,
            isTimedOut = false,
        ).toOutcome()
        assertEquals(SignInOutcome.NUMBER_MISMATCH, outcome)
    }

    @Test fun `an unsigned approval is no valid fingerprint`() {
        val outcome = SignInReplyFacts(
            isConnected = false,
            answer = SignInAnswer.NoValidFingerprint,
            isAnsweredByOwner = true,
            isTimedOut = false,
        ).toOutcome()
        assertEquals(SignInOutcome.NO_VALID_FINGERPRINT, outcome)
    }

    @Test fun `an owner approval whose connection could not be saved is declined`() {
        val outcome = SignInReplyFacts(
            isConnected = false,
            answer = SignInAnswer.Approved,
            isAnsweredByOwner = true,
            isTimedOut = false,
        ).toOutcome()
        assertEquals(SignInOutcome.DECLINED, outcome)
    }
}

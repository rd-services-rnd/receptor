package receptor.core.auth

import receptor.core.testIds
import kotlin.test.Test
import kotlin.test.assertEquals

class SignInAnswerTest {
    private val match = MatchNumber.build(testIds())
    private val wrong = match.choices.first { it != match.answer }

    @Test fun connectsOnlyWithTheRightNumberAndAValidFingerprint() {
        assertEquals(SignInAnswer.Approved, SignInAnswer.decide(approved = true, signed = true, match, match.answer))
    }

    @Test fun anApprovalWithoutAPickedNumberDoesNotConnect() {
        assertEquals(SignInAnswer.WrongNumber, SignInAnswer.decide(approved = true, signed = true, match, null))
    }

    @Test fun anApprovalWithTheWrongNumberDoesNotConnect() {
        assertEquals(SignInAnswer.WrongNumber, SignInAnswer.decide(approved = true, signed = true, match, wrong))
        assertEquals(SignInAnswer.WrongNumber, SignInAnswer.decide(approved = true, signed = true, match, "7"))
    }

    @Test fun aWrongPickIsRecordedAsSuchEvenThoughItDeclines() {
        assertEquals(SignInAnswer.WrongNumber, SignInAnswer.decide(approved = false, signed = false, match, wrong))
    }

    @Test fun theRightNumberStillNeedsAValidFingerprint() {
        assertEquals(SignInAnswer.NoValidFingerprint, SignInAnswer.decide(approved = true, signed = false, match, match.answer))
    }

    @Test fun aPlainDeclineIsADecline() {
        assertEquals(SignInAnswer.Declined, SignInAnswer.decide(approved = false, signed = false, match, null))
    }
}

package receptor.core.approval

import receptor.core.auth.SignInAnswer
import receptor.core.auth.SignInOutcome

data class SignInReplyFacts(
    val isConnected: Boolean,
    val answer: SignInAnswer,
    val isAnsweredByOwner: Boolean,
    val isTimedOut: Boolean,
) {
    fun toOutcome(): SignInOutcome = when {
        isConnected -> SignInOutcome.APPROVED
        answer == SignInAnswer.WrongNumber -> SignInOutcome.NUMBER_MISMATCH
        answer == SignInAnswer.NoValidFingerprint -> SignInOutcome.NO_VALID_FINGERPRINT
        isTimedOut || (answer == SignInAnswer.Declined && !isAnsweredByOwner) -> SignInOutcome.NO_ANSWER
        else -> SignInOutcome.DECLINED
    }
}

package app.receptor.broker.activity

import app.receptor.broker.R
import androidx.annotation.StringRes
import receptor.core.auth.SignInOutcome

@StringRes
fun toSignInSentence(outcome: String): Int = when (SignInOutcome.find(outcome)) {
    SignInOutcome.REQUESTED -> R.string.feed_sign_in_requested
    SignInOutcome.APPROVED -> R.string.feed_connected_as
    SignInOutcome.NO_ANSWER -> R.string.feed_didnt_answer_sign_in
    SignInOutcome.NUMBER_MISMATCH -> R.string.feed_didnt_connect_number_mismatch
    SignInOutcome.NO_VALID_FINGERPRINT, SignInOutcome.DECLINED, null -> R.string.feed_didnt_connect
}

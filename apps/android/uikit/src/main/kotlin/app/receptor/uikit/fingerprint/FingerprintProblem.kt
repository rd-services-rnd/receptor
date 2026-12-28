package app.receptor.uikit.fingerprint

import android.content.Context
import app.receptor.uikit.R

sealed interface FingerprintProblem {
    data object NoneEnrolled : FingerprintProblem
    data object Lockout : FingerprintProblem
    data object Unavailable : FingerprintProblem
    data class Failed(val reason: String) : FingerprintProblem
}

fun FingerprintProblem.toText(context: Context): String = when (this) {
    FingerprintProblem.NoneEnrolled -> context.getString(R.string.common_fingerprint_none_enrolled)
    FingerprintProblem.Lockout -> context.getString(R.string.common_fingerprint_lockout)
    FingerprintProblem.Unavailable -> context.getString(R.string.common_fingerprint_unavailable)
    is FingerprintProblem.Failed -> context.getString(R.string.common_fingerprint_failed, reason)
}

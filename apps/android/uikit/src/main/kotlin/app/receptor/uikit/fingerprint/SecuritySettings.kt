package app.receptor.uikit.fingerprint

import android.content.ActivityNotFoundException
import android.content.Context
import receptor.core.FailureRecorder

fun openSecurity(context: Context, recordFailure: FailureRecorder) {
    try {
        context.startActivity(SecurityIntents.buildEnrol())
    } catch (_: ActivityNotFoundException) {
        recordFailure("Fingerprint enrolment page missing")
        context.startActivity(SecurityIntents.buildSettings())
    }
}

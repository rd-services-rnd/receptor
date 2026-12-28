package app.receptor.broker.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerLog
import app.receptor.broker.apps.openIntentOrAppInfo
import app.receptor.uikit.fingerprint.Fingerprint
import app.receptor.uikit.fingerprint.SecurityIntents
import app.receptor.uikit.fingerprint.rememberFingerprint as rememberKitFingerprint

@Composable
fun rememberFingerprint(): Fingerprint {
    val context = LocalContext.current
    return rememberKitFingerprint(BrokerLog::recordFailure) { openSecurity(context) }
}

fun openSecurity(context: Context) {
    openIntentOrAppInfo(context, SecurityIntents.buildEnrol(), SecurityIntents.buildSettings())
}

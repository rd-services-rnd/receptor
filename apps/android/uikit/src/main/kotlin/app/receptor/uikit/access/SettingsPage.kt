package app.receptor.uikit.access

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import receptor.core.FailureRecorder

fun buildAppInfoIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

class SettingsPage internal constructor(val hasFailed: Boolean, private val launch: (Intent) -> Unit) {
    fun open(intent: Intent) = launch(intent)
}

@Composable
fun rememberSettingsPage(recordFailure: FailureRecorder): SettingsPage {
    val context = LocalContext.current
    var hasFailed by remember { mutableStateOf(false) }
    return SettingsPage(hasFailed) { intent -> hasFailed = !context.tryToOpen(intent, recordFailure) }
}

private fun Context.tryToOpen(intent: Intent, recordFailure: FailureRecorder): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    recordFailure("Android settings page missing")
    false
} catch (_: SecurityException) {
    recordFailure("Android settings page refused")
    false
}

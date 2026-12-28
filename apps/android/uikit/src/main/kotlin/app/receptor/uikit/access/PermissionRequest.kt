package app.receptor.uikit.access

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import receptor.core.abilities.PermissionRefusals

class PermissionRequest internal constructor(private val refused: List<String>, private val launch: (Array<String>) -> Unit) {
    fun isRefused(permissions: List<String>): Boolean = permissions.any { it in refused }

    fun ask(permissions: List<String>) = launch(permissions.toTypedArray())
}

internal fun listRefusedForGood(answers: Map<String, Boolean>, canAskAgain: (String) -> Boolean): Set<String> {
    val refused = answers.filterValues { !it }.keys
    return PermissionRefusals.build(refused, rationaleBefore = emptySet(), refused.filter(canAskAgain).toSet()).blocked
}

@Composable
fun rememberPermissionRequest(): PermissionRequest {
    val activity: Activity = checkNotNull(LocalActivity.current)
    var refused by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answers ->
        refused = ArrayList(listRefusedForGood(answers, activity::shouldShowRequestPermissionRationale))
    }
    return PermissionRequest(refused, launcher::launch)
}

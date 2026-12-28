package app.receptor.module.screen.avoid

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.SecureFlagPolicy
import app.receptor.module.screen.R
import app.receptor.module.screen.ScreenLog
import app.receptor.module.screen.ScreenProtection
import app.receptor.uikit.apps.listInstalledApps
import app.receptor.uikit.fingerprint.openSecurity
import app.receptor.uikit.fingerprint.rememberFingerprint
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.touch.CoveredTouchNotice
import app.receptor.uikit.touch.CoveredTouches
import app.receptor.uikit.touch.ignoreCoveredTouches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.catchAndRecordFailure

@Composable
internal fun AvoidPages(activity: Activity, touches: CoveredTouches) {
    var isOfferingNotices by rememberSaveable { mutableStateOf(false) }
    if (isOfferingNotices) {
        val request = rememberLauncherForActivityResult(RequestPermission()) { activity.finish() }
        PauseNoticesPage(touches, onTurnOn = { request.launch(Manifest.permission.POST_NOTIFICATIONS) }, onLeave = activity::finish)
    } else {
        ChooseAvoidedApps(activity, touches) { wasFirstSave ->
            val permission = Manifest.permission.POST_NOTIFICATIONS
            val isAllowed = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            val canExplainAgain = activity.shouldShowRequestPermissionRationale(permission)
            if (shouldOfferPauseNotices(isAllowed, wasFirstSave, canExplainAgain)) isOfferingNotices = true else activity.finish()
        }
    }
}

@Composable
private fun ChooseAvoidedApps(activity: Activity, touches: CoveredTouches, onSaved: (wasFirstSave: Boolean) -> Unit) {
    val apps by produceState<AvoidableApps?>(null) {
        value = withContext(Dispatchers.IO) { AvoidableApps(listInstalledApps(activity), ScreenProtection.readAvoidList(activity)) }
    }
    val resumed = rememberResumeCount()
    val arePauseNoticesOff = remember(resumed) { !ScreenProtection.canNotifyOwner(activity) }
    var picked by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var isLeaving by rememberSaveable { mutableStateOf(false) }
    val choice = apps?.let { AvoidChoice(it.saved, picked?.toSet() ?: it.saved.packages) }
    val finishSaving by rememberUpdatedState { onSaved(choice?.isFirst == true) }
    val saveTitle = stringResource(R.string.save_selection)
    val fingerprint = rememberFingerprint(
        ScreenLog::recordFailure,
        problemSheet = Modifier.ignoreCoveredTouches(touches),
        securePolicy = SecureFlagPolicy.SecureOn,
        openSecurity = { openSecurity(activity, ScreenLog::recordFailure) },
    )
    val scope = rememberCoroutineScope()
    val saving = remember {
        AvoidListSaving(
            scope,
            isAsking = { fingerprint.isAsking },
            askFingerprint = { onSuccess -> fingerprint.ask(saveTitle, then = onSuccess) },
            write = { chosen -> withContext(Dispatchers.IO) { saveAvoidList(activity, chosen) } },
            onSaved = { finishSaving() },
        )
    }
    val isSaving = saving.state == AvoidListSaving.State.SAVING
    fun leave() {
        if (isSaving) return
        if (choice?.canSave == true) isLeaving = true else activity.finish()
    }
    BackHandler(onBack = ::leave)
    val view = if (apps == null || choice == null) null else {
        AvoidListView(apps!!, choice, isSaving || fingerprint.isAsking, saving.state == AvoidListSaving.State.FAILED, arePauseNoticesOff)
    }
    AvoidListPage(
        view,
        touches,
        AvoidListActions(
            onUp = ::leave,
            onChoose = { picked = ArrayList(it) },
            onSave = { choice?.let { saving.save(it.chosen) } },
            onOpenNotices = { openNoticeSettings(activity) },
        ),
    )
    if (isLeaving && choice != null) LeaveDialog(choice.isFirst, onStay = { isLeaving = false }, onLeave = activity::finish)
}

@Composable
internal fun LeaveDialog(isFirst: Boolean, onStay: () -> Unit, onLeave: () -> Unit) {
    val touches = remember { CoveredTouches() }
    ConfirmDialog(
        title = stringResource(R.string.leave_title),
        text = stringResource(R.string.avoid_needed).takeIf { isFirst },
        action = SheetAction(stringResource(R.string.leave), SheetAction.Kind.PLAIN, onLeave),
        onDismiss = onStay,
        modifier = Modifier.ignoreCoveredTouches(touches),
        dismissText = stringResource(R.string.keep_editing),
        securePolicy = SecureFlagPolicy.SecureOn,
        notice = if (touches.hasIgnoredTouch) { { CoveredTouchNotice(touches) } } else null,
    )
}

private fun saveAvoidList(activity: Activity, chosen: Set<String>): Boolean =
    ScreenLog::recordFailure.catchAndRecordFailure("Could not save the list of apps to avoid") {
        check(ScreenProtection.save(activity, chosen))
    }.isSuccess

private fun openNoticeSettings(activity: Activity) {
    ScreenLog::recordFailure.catchAndRecordFailure("Could not open the notice settings") {
        activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
    }
}

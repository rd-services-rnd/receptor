package app.receptor.module.sms.access

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.module.sms.R
import app.receptor.module.sms.TextsLog
import app.receptor.uikit.access.AccessRow
import app.receptor.uikit.access.AccessRows
import app.receptor.uikit.access.RefusedAccess
import app.receptor.uikit.access.SettingsPageFailure
import app.receptor.uikit.access.buildAppInfoIntent
import app.receptor.uikit.access.rememberPermissionRequest
import app.receptor.uikit.access.rememberSettingsPage
import app.receptor.uikit.access.restrictedSettingsStep
import app.receptor.uikit.access.toAccessValue
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens

@Composable
internal fun TextsPages(onLeave: () -> Unit) {
    val context = LocalContext.current
    val request = rememberPermissionRequest()
    val settings = rememberSettingsPage(TextsLog::recordFailure)
    val permissions = remember(rememberResumeCount()) { TextsPermissions.get(context) }
    val actions = TextsActions(
        onAllow = { request.ask(TextsPermissions.ALL) },
        onOpenAppInfo = { settings.open(buildAppInfoIntent(context)) },
        onOpenSimSettings = { settings.open(Intent(Settings.ACTION_MANAGE_ALL_SIM_PROFILES_SETTINGS)) },
        onLeave = onLeave,
    )
    TextsPage(permissions, request.isRefused(TextsPermissions.ALL), actions) { SettingsPageFailure(settings) }
}

internal class TextsActions(val onAllow: () -> Unit, val onOpenAppInfo: () -> Unit, val onOpenSimSettings: () -> Unit, val onLeave: () -> Unit)

@Composable
internal fun TextsPage(permissions: TextsPermissions, isRefused: Boolean, actions: TextsActions, failure: @Composable () -> Unit = {}) {
    Page(stringResource(R.string.texts_module_title), actions.onLeave) {
        Para(stringResource(R.string.disclosure_texts))
        AccessRows(listPermissionRows(permissions))
        when (permissions.toNeed(isRefused)) {
            TextsNeed.PERMISSION -> {
                Gap()
                FilledButton(stringResource(R.string.texts_allow), actions.onAllow, Modifier.fillMaxWidth())
            }
            TextsNeed.WAY_PAST_REFUSAL -> RefusedAccess(
                listOf(restrictedSettingsStep(), stringResource(R.string.texts_refused_step)), actions.onOpenAppInfo, actions.onAllow,
            )
            TextsNeed.DEFAULT_SIM -> {
                Para(stringResource(R.string.texts_sim_needed), quiet = true, top = Dimens.labelGap)
                Gap()
                FilledButton(stringResource(R.string.texts_open_sim_settings), actions.onOpenSimSettings, Modifier.fillMaxWidth())
            }
            TextsNeed.NOTHING -> Unit
        }
        failure()
        Para(stringResource(R.string.texts_choose_in_receptor), quiet = true, top = Dimens.section)
    }
}

@Composable
private fun listPermissionRows(permissions: TextsPermissions): List<AccessRow> = listOf(
    AccessRow(stringResource(R.string.texts_read), toAccessValue(permissions.canRead)),
    AccessRow(stringResource(R.string.texts_receive), toAccessValue(permissions.canReceive)),
    AccessRow(stringResource(R.string.texts_send), toAccessValue(permissions.canSend)),
    AccessRow(
        stringResource(R.string.texts_default_sim),
        stringResource(if (permissions.hasDefaultSim) R.string.texts_sim_set else R.string.texts_sim_not_set),
    ),
)

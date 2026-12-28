package app.receptor.broker.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.apps.listPickableApps
import app.receptor.broker.ui.AppList
import app.receptor.broker.ui.AppIcon
import app.receptor.broker.ui.countedStringResource
import app.receptor.uikit.page.CheckRow
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HideAppsSheet(app: BrokerApp, alreadyHidden: Set<String>, onDismiss: () -> Unit) {
    val apps by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) { listPickableApps(app) }.filter { (packageName, _) -> packageName !in alreadyHidden }
    }
    HideAppsSheet(apps, onDismiss) { chosen -> chosen.forEach { (packageName, label) -> hideFromAgents(app, packageName, label) } }
}

@Composable
internal fun HideAppsSheet(apps: List<Pair<String, String>>?, onDismiss: () -> Unit, onHide: (List<Pair<String, String>>) -> Unit) {
    var ticked by rememberSaveable { mutableStateOf(listOf<String>()) }
    val chosen = apps.orEmpty().filter { (packageName, _) -> packageName in ticked }
    val hide = if (chosen.isEmpty()) stringResource(R.string.apps_hide_count_none)
        else countedStringResource(R.string.apps_hide_count_one, R.string.apps_hide_count_other, chosen.size, chosen.size)
    ConfirmSheet(
        stringResource(R.string.setup_hide_apps),
        SheetAction(hide, SheetAction.Kind.PLAIN, dismissOnClick = true, isEnabled = chosen.isNotEmpty()) { onHide(chosen) },
        onDismiss,
        hasOwnScroll = true,
    ) {
        AppList(apps, Modifier.padding(top = Dimens.itemGap)) { packageName, label ->
            CheckRow(label, packageName in ticked, { isTicked -> ticked = if (isTicked) ticked + packageName else ticked - packageName },
                leading = { AppIcon(packageName) })
        }
    }
}

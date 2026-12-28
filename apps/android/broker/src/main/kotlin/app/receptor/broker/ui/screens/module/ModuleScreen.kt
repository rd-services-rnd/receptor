package app.receptor.broker.ui.screens.module

import app.receptor.broker.modules.findModuleSection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.openAppInfo
import app.receptor.uikit.sheet.ConfirmDialog
import kotlinx.coroutines.launch
import app.receptor.uikit.R as KitR

@Composable
internal fun ModuleScreen(app: BrokerApp, nav: Nav, packageName: String, tick: Long) {
    val state = remember(tick, packageName) { findModulePageState(app, packageName) }
    if (state == null) {
        LaunchedEffect(packageName) { nav.pop() }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasChangedSince by remember { mutableStateOf(false) }
    val review = state.review
    val actions = ModulePageActions(
        onUp = { nav.pop() },
        findRefusal = { picks -> review?.let { app.modules.findTurnOnRefusal(it, picks) } },
        approve = { picks -> if (review != null) scope.launch { hasChangedSince = !app.modules.approve(review, picks) } },
        turnOff = { scope.launch { app.modules.turnOff(packageName) } },
        openAppInfo = { openAppInfo(context, packageName) },
        openModule = { nav.pushOrReturnTo(Route.Module(it)) },
    )
    ModulePage(state, actions) { ModuleControls(app, nav, state.row, tick) }
    if (hasChangedSince) {
        ConfirmDialog(
            null, stringResource(R.string.modules_review_again), action = null, onDismiss = { hasChangedSince = false },
            dismissText = stringResource(KitR.string.common_close),
        )
    }
}

internal fun findModulePageState(app: BrokerApp, packageName: String): ModulePageState? {
    val modules = app.modules
    val installed = modules.listInstalled()
    val row = findModuleSection(installed)?.firstOrNull { it.packageName == packageName } ?: return null
    val review = modules.findApproval(packageName)
    return ModulePageState(row, installed, review, review?.let(modules::listContested).orEmpty(), modules.listDependents(packageName))
}

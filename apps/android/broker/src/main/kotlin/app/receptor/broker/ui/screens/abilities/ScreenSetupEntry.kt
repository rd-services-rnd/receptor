package app.receptor.broker.ui.screens.abilities

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.apps.openIntent
import app.receptor.broker.modules.InstalledModules
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.modules.ModuleInterface
import receptor.core.modules.screen.ScreenSetup

internal class ScreenSetupEntry(private val modules: InstalledModules, private val context: Context) {
    var couldNotOpen by mutableStateOf(false)
        private set

    fun open() {
        couldNotOpen = !openAvoidList(context, modules)
    }
}

@Composable
internal fun rememberScreenSetupEntry(app: BrokerApp): ScreenSetupEntry {
    val context = LocalContext.current
    return remember(context) { ScreenSetupEntry(app.modules, context) }
}

@Composable
internal fun rememberScreenSetup(app: BrokerApp, tick: Long, resumed: Int): ScreenSetup =
    produceState(ScreenSetup.UNKNOWN, tick, resumed) { value = app.screenSetup.read() }.value

@Composable
internal fun ScreenSetupRow(couldNotOpen: Boolean, onOpen: () -> Unit) {
    ListRow(
        stringResource(R.string.modules_screen_finish),
        icon = Glyphs.warning,
        subtitle = stringResource(if (couldNotOpen) R.string.modules_screen_unavailable else R.string.modules_screen_avoid),
        subtitleTint = if (couldNotOpen) ReceptorTheme.colors.danger else ReceptorTheme.colors.text2,
        onClick = onOpen,
    )
}

private fun openAvoidList(context: Context, modules: InstalledModules): Boolean {
    val provider = modules.findProvider(ModuleInterface.Standard.SCREEN.version) ?: return false
    val activity = modules.findSettingsActivity(provider) ?: return false
    return openIntent(context, Intent().setClassName(provider.packageName, activity))
}

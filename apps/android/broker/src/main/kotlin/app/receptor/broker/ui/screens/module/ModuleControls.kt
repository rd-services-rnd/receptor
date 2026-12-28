package app.receptor.broker.ui.screens.module

import app.receptor.broker.modules.ModuleRow
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.openIntentWithoutAppInfo
import app.receptor.broker.ui.screens.abilities.RiskSwitchRows
import app.receptor.broker.ui.screens.abilities.ScreenSetupRow
import app.receptor.broker.ui.screens.abilities.rememberScreenSetup
import app.receptor.broker.ui.screens.abilities.rememberScreenSetupEntry
import app.receptor.broker.ui.screens.agent.SitesLimit
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.pin.LockScreenPin
import receptor.core.modules.screen.ScreenSetup

@Composable
internal fun ModuleControls(app: BrokerApp, nav: Nav, row: ModuleRow, tick: Long) {
    val serving = remember(row) { Standard.entries.filter { it.version in row.primary.serving } }
    if (Standard.SCREEN in serving) ScreenSetupSection(app, tick)
    ModuleAgents(app, nav, serving, tick)
    ModuleSwitches(app, row)
    if (Standard.SCREEN_PIN in serving) SavedPinsSection(app, row, tick)
    if (Standard.CODE in serving) {
        SectionLabel(stringResource(R.string.abilities_limits))
        Group { item { SitesLimit(app, nav, tick) } }
        InstalledSandboxes(app, tick)
    }
    if (Standard.SCREEN_PIN !in serving && row.primary.candidate.parsed?.settings?.activity != null) {
        Gap()
        Group { item { ModuleSettingsRow(app, row, toSettingsRowTitle(serving, row.label)) } }
    }
}

@Composable
private fun toSettingsRowTitle(serving: List<Standard>, label: String): String =
    if (Standard.SCREEN in serving) stringResource(R.string.modules_screen_apps_to_avoid) else stringResource(R.string.modules_settings_in, label)

@Composable
private fun ScreenSetupSection(app: BrokerApp, tick: Long) {
    if (rememberScreenSetup(app, tick, rememberResumeCount()) != ScreenSetup.NEEDS_AVOID_LIST) return
    val entry = rememberScreenSetupEntry(app)
    Gap(Dimens.inset)
    Group { item { ScreenSetupRow(entry.couldNotOpen, entry::open) } }
}

@Composable
private fun ModuleSwitches(app: BrokerApp, row: ModuleRow) {
    val declared = remember(row) { row.primary.listApprovedSwitches() }
    if (declared.isEmpty()) return
    SectionLabel(stringResource(R.string.modules_switches))
    RiskSwitchRows(app, Risks.listOffered(app).filter { risk -> declared.any { it.ability == risk.ability } }, declared)
}

internal fun buildModuleSettingsIntent(packageName: String, activity: String): Intent = Intent().setClassName(packageName, activity)

@Composable
internal fun ModuleSettingsRow(app: BrokerApp, row: ModuleRow, title: String, value: String? = null) {
    val context = LocalContext.current
    var couldNotOpen by remember { mutableStateOf(false) }
    val candidate = row.primary.candidate
    ListRow(
        title, value = value, trailing = Trailing.Outside,
        subtitle = if (couldNotOpen) stringResource(R.string.modules_settings_unavailable, row.label) else null,
        subtitleTint = ReceptorTheme.colors.danger,
        onClick = {
            val activity = app.modules.findSettingsActivity(candidate)
            couldNotOpen = activity == null ||
                !openIntentWithoutAppInfo(context, buildModuleSettingsIntent(candidate.packageName, activity))
        },
    )
}

@Composable
internal fun rememberUnfinishedModule(app: BrokerApp, rows: List<ModuleRow>, tick: Long, resumed: Int): Set<String> {
    val serving = remember(rows) { rows.filter { it.isOn }.flatMap { row -> row.primary.serving.map { it to row.packageName } }.toMap() }
    val screen = serving[Standard.SCREEN.version]?.takeIf { rememberScreenSetup(app, tick, resumed) == ScreenSetup.NEEDS_AVOID_LIST }
    val pin = serving[Standard.SCREEN_PIN.version]?.takeIf {
        Risks.isSwitchedOn(app, Risks.Switch.UNLOCK_PIN) && rememberSavedLockScreenPin(app, tick, resumed) == LockScreenPin.MISSING
    }
    return setOfNotNull(screen, pin)
}

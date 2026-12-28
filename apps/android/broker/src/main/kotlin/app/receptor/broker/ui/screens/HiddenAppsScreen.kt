package app.receptor.broker.ui.screens

import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import receptor.core.apps.AppLabels.Fallback
import app.receptor.broker.ui.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import receptor.core.audit.AuditAction
import receptor.core.policy.HiddenAppsList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.receptor.broker.R
import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.Risks
import receptor.core.modules.ModuleInterface.Standard
import app.receptor.broker.ui.screens.module.toAppPinCount
import app.receptor.broker.ui.screens.abilities.toLastUsedText

@Composable
fun HiddenAppsScreen(app: BrokerApp, nav: Nav, tick: Long) {
    val resumed = rememberResumeCount()
    val full = remember(tick) { Risks.isSwitchedOn(app, Risks.Switch.FULL_ACCESS) }
    val savedPins = rememberSavedPins(app, tick, resumed)
    val pins = savedPins?.listAppPackages().orEmpty().toSet()
    val pinProvider = remember(tick) { app.modules.findProvider(Standard.SCREEN_PIN.version) }
    val ruleOf = remember(tick) { app.prefs.apps() }
    val list = remember(tick, resumed, pins) {
        HiddenAppsList.build(
            allowed = ruleOf.filterValues { it.allowed }.keys,
            declined = ruleOf.filterValues { !it.allowed }.keys,
            handHidden = app.denyList.listHandHidden(),
            pinned = pins,
            isInstalled = { isInstalled(app, it) },
        )
    }
    fun labelOf(pkg: String) = app.labels.readOrUsePackageName(pkg, Fallback.MISSING_PACKAGE)
    fun listByLabel(pkgs: List<String>) = pkgs.map { it to labelOf(it) }.sortedBy { it.second.lowercase() }
    val allowed = remember(list) { listByLabel(list.allowed) }
    val notAllowed = remember(list) { listByLabel(list.notAllowed) }
    val hand = remember(list) { listByLabel(list.handHidden) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }

    @Composable
    fun findPinSavedLine(pkg: String): String? = if (pkg in pins) stringResource(R.string.abilities_pin_saved) else null

    Page(stringResource(R.string.abilities_apps), nav) {
        Gap(8.dp)
        if (full) Para(stringResource(R.string.abilities_apps_full_access))

        SectionLabel(stringResource(R.string.abilities_allowed))
        Group {
            allowed.forEach { (pkg, label) ->
                item {
                    ListRow(label, leading = { AppIcon(pkg) }, onClick = { nav.push(Route.AppPage(pkg)) },
                        value = toLastUsedText(ruleOf[pkg]?.lastUsed ?: 0),
                        subtitle = findPinSavedLine(pkg))
                }
            }
            item { ListRow(stringResource(R.string.abilities_allow_an_app), icon = Glyphs.plus, onClick = { picking = "allow" }) }
        }
        if (notAllowed.isNotEmpty()) {
            SectionLabel(stringResource(R.string.abilities_not_allowed))
            Group {
                notAllowed.forEach { (pkg, label) ->
                    item {
                        ListRow(label, leading = { AppIcon(pkg) }, onClick = { nav.push(Route.AppPage(pkg)) },
                            value = if (pkg in ruleOf) null else stringResource(R.string.abilities_asks_first_time),
                            subtitle = findPinSavedLine(pkg))
                    }
                }
            }
        }
        Para(stringResource(R.string.abilities_apps_others_ask), quiet = true, top = 8.dp)
        if (pinProvider != null) {
            Gap(Dimens.itemGap)
            Group {
                item {
                    ListRow(
                        stringResource(R.string.modules_pin_app_pins), subtitle = stringResource(R.string.modules_pin_kept_in, pinProvider.pkg.label),
                        value = savedPins?.let { toAppPinCount(it) }, onClick = { nav.push(Route.Module(pinProvider.packageName)) },
                    )
                }
            }
        }

        SectionLabel(stringResource(R.string.abilities_hidden_by_you))
        Group {
            hand.forEach { (pkg, label) ->
                item { ListRow(label, leading = { AppIcon(pkg) }, onClick = { nav.push(Route.AppPage(pkg)) }) }
            }
            item { ListRow(stringResource(R.string.setup_hide_apps), icon = Glyphs.plus, onClick = { picking = "hide" }) }
        }
        if (!full) Para(stringResource(R.string.abilities_hidden_note), quiet = true, top = 8.dp)
    }

    when (picking) {
        "allow" -> AppPicker(stringResource(R.string.abilities_allow_an_app), receptor.core.policy.AppAllowance.buildAllowPickerExclusions(app.denyList.listHiddenPackages(), list.allowed), onDismiss = { picking = null }) { pkg, _ ->
            picking = null
            nav.push(Route.AppPage(pkg))
        }
        "hide" -> HideAppsSheet(app, app.denyList.listHiddenPackages()) { picking = null }
    }
}

internal fun hideFromAgents(app: BrokerApp, pkg: String, label: String) {
    app.denyList.hide(pkg)
    app.ownerDid(AuditAction.DENYLIST_ADD, label)
}

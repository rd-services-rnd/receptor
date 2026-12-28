package app.receptor.broker.ui.screens.abilities

import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.AbilityStatusText
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.ui.*
import receptor.core.abilities.AbilityId
import receptor.core.modules.screen.ScreenSetup
import app.receptor.broker.ui.screens.agent.AbilityAgents
import app.receptor.broker.ui.screens.agent.AppsLimit
import app.receptor.broker.ui.screens.agent.PeopleLimit
import app.receptor.broker.ui.screens.files.SharedFilesSections
import app.receptor.broker.ui.screens.module.ProviderModuleRow
import app.receptor.broker.ui.screens.module.findAbilityProvider
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.broker.ui.screens.rememberPhoneAbilitySwitches

@Composable
fun AbilityScreen(app: BrokerApp, nav: Nav, id: AbilityId, tick: Long, agentId: String? = null) {
    val resumed = rememberResumeCount()
    val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
    val ability = Abilities.listFor(facts).find { it.id == id }
    if (ability == null) {
        LaunchedEffect(Unit) { nav.pop() }
        return
    }
    val on = remember(tick, resumed) { app.prefs.isAbilityOn(id) }
    val agents = remember(tick, resumed) { OwnerPermissions.listAgents(app) }
    val asker = rememberPermissionAsker(app)
    val phoneSwitches = rememberPhoneAbilitySwitches(app, agents, rememberGrantActions(app), asker, guide = nav::pushAndroidAccess)
    val access = remember(facts, ability) { Abilities.toStatus(facts, isChosen = true, ability) }
    val setupEntry = rememberScreenSetupEntry(app)
    val screenSetup = if (id == AbilityId.SCREEN) rememberScreenSetup(app, tick, resumed) else ScreenSetup.UNKNOWN

    val provider = remember(tick, resumed) { findAbilityProvider(app, id) }

    Page(stringResource(ability.title), nav) {
        if (id == AbilityId.LOCATION && on) PlacesStoppedBanner(app)
        Gap(Dimens.labelGap)
        Group {
            item {
                ListRow(
                    stringResource(if (on) R.string.abilities_status_on else R.string.common_off),
                    subtitle = stringResource(ability.line),
                    enabled = access.canBeSwitched(on),
                    trailing = Trailing.Switch(on) { phoneSwitches.change(id, it) },
                )
            }
            if (id == AbilityId.SCREEN && on && screenSetup == ScreenSetup.NEEDS_AVOID_LIST) {
                item { ScreenSetupRow(setupEntry.couldNotOpen, setupEntry::open) }
            }
        }
        AbilityAgents(app, ability, on, access.canBeSwitched(on), agents, tick, resumed, asker, phoneSwitches, agentId)
        if (id == AbilityId.FILES) SharedFilesSections(app, nav, tick, resumed)
        if (id in LIMITED || ability.parts.isNotEmpty() || provider != null) {
            SectionLabel(stringResource(R.string.abilities_limits))
            Group {
                when (id) {
                    AbilityId.MESSAGES -> item { PeopleLimit(app, nav, tick, forMessages = true) }
                    AbilityId.SCREEN -> item { AppsLimit(app, nav, tick, resumed) }
                    else -> Unit
                }
                if (ability.parts.isNotEmpty()) {
                    item {
                        ListRow(
                            stringResource(R.string.abilities_androids_access),
                            subtitle = stringResource(AbilityStatusText.toAndroidLabel(access)),
                            onClick = { nav.pushAndroidAccess(id) },
                        )
                    }
                }
                provider?.let { item { ProviderModuleRow(it) { nav.push(Route.Module(it.packageName)) } } }
            }
        }
    }
}

private val LIMITED = setOf(AbilityId.MESSAGES, AbilityId.SCREEN)

@Composable
private fun PlacesStoppedBanner(app: BrokerApp) {
    val hasStopped by app.places.hasStopped.collectAsState()
    if (!hasStopped) return
    Banner(
        stringResource(R.string.abilities_places_stopped),
        actions = listOf(BannerAction(stringResource(KitR.string.common_try_again)) { app.places.refresh() }),
    )
}

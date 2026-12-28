package app.receptor.broker.ui.screens.abilities

import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.*
import receptor.core.abilities.NextGrant
import receptor.core.policy.ModeText
import app.receptor.broker.ui.screens.agent.AppsLimit
import app.receptor.broker.ui.screens.agent.PeopleLimit
import app.receptor.broker.ui.screens.agent.SitesLimit
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.broker.ui.screens.rememberPhoneAbilitySwitches

@Composable
fun AbilitiesScreen(app: BrokerApp, nav: Nav, isTab: Boolean, tick: Long) {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
    val chosen = remember(tick, resumed) { Abilities.listChosen(app) }
    val agents = remember(tick, resumed) { OwnerPermissions.listAgents(app) }
    val rows = remember(facts, chosen, agents, tick, resumed, context) {
        Abilities.toGroups(Abilities.listFor(facts)).mapValues { (_, abilities) ->
            abilities.map { ability ->
                val status = Abilities.toStatus(facts, ability.id in chosen, ability)
                val enabled = agents.map { it.connection }.filter { app.prefs.isAgentAbilityOn(it.id, ability.id) }
                val text = PhoneAbilityText.build(status, agents.size, enabled.map { it.name }, context::getStringWithArgs)
                Triple(ability, status, text)
            }
        }
    }
    val stepsLeft = remember(facts, chosen) { Abilities.planGrants(facts, chosen).size }
    val grantActions = rememberGrantActions(app)
    val phoneSwitches = rememberPhoneAbilitySwitches(app, agents, grantActions, guide = nav::pushAndroidAccess)
    val colors = ReceptorTheme.colors

    val scroll = rememberScrollState()
    ScrollToTopOnReselect(nav, scroll::animateScrollToTop)

    Page(stringResource(R.string.common_abilities), onUp = nav.findUp(isTab), state = scroll) {
        if (stepsLeft > 0) {
            Gap(Dimens.labelGap)
            Group {
                item {
                    ListRow(
                        stringResource(R.string.mode_finish),
                        subtitle = countedStringResource(R.string.mode_finish_one, R.string.mode_finish_other, stepsLeft, stepsLeft),
                        onClick = { nav.pushGrantWalk() },
                    )
                }
            }
        }
        rows.forEach { (group, inGroup) ->
            SectionLabel(stringResource(group.title))
            Group {
                inGroup.forEach { (ability, status, text) ->
                    item {
                        val step = (Abilities.findNextGrant(facts, ability.id) as? NextGrant.Ask)?.step
                        val rowAction = if (text.needsAccess && step != null) {
                            val label = grantActions.buttonLabel(step)
                            Trailing.Pill(stringResource(label)) {
                                grantActions.request(step) { nav.pushAndroidAccess(ability.id) }
                            }
                        } else {
                            Trailing.Switch(ability.id in chosen, enabled = status.canBeSwitched(ability.id in chosen)) {
                                phoneSwitches.change(ability.id, it)
                            }
                        }
                        ListRow(
                            stringResource(ability.title),
                            subtitle = text.line,
                            icon = ability.icon,
                            subtitleTint = if (text.needsAccess) colors.ask else colors.text2,
                            trailing = rowAction,
                            onClick = { nav.push(Route.Ability(ability.id)) },
                        )
                    }
                }
            }
        }
        SectionLabel(stringResource(R.string.abilities_limits))
        Group {
            item { PeopleLimit(app, nav, tick) }
            item { AppsLimit(app, nav, tick, resumed) }
            item { SitesLimit(app, nav, tick) }
            if (Risks.listOffered(app).isNotEmpty()) item {
                val pins = rememberSavedPins(app, tick, resumed)
                val risk = remember(tick, resumed, pins) { pins?.let { Risks.level(app, it) } }
                ListRow(
                    stringResource(R.string.abilities_risky),
                    subtitle = risk?.let(ModeText::toRiskTitle),
                    onClick = { nav.push(Route.NeverAllowed) },
                )
            }
        }
    }
}

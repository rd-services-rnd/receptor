package app.receptor.broker.ui.screens.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.PermissionAsker
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.broker.ui.rememberPermissionAsker
import app.receptor.broker.ui.screens.PhoneAbilitySwitches
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.broker.ui.screens.rememberPhoneAbilitySwitches
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.abilities.AbilityChoice
import receptor.core.auth.Connection
import receptor.core.policy.AgentAbilityChange
import receptor.core.policy.AgentSettings
import receptor.core.policy.ModeText

@Composable
internal fun ConnectionAbilities(app: BrokerApp, nav: Nav, connection: Connection, tick: Long) {
    val resumed = rememberResumeCount()
    val asker = rememberPermissionAsker(app)
    val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
    val phoneChoices = remember(tick, resumed) { Abilities.listChosen(app) }
    val settings = remember(connection.id, tick, resumed) { OwnerPermissions.findAgent(app, connection.id)?.settings }
    val agents = remember(tick, resumed) { OwnerPermissions.listAgents(app) }
    val phoneSwitches = rememberPhoneAbilitySwitches(app, agents, rememberGrantActions(app), asker, guide = nav::pushAndroidAccess)
    SectionLabel(stringResource(R.string.common_abilities))
    val (on, off) = remember(facts, phoneChoices) { Abilities.toOwnerOrder(Abilities.listFor(facts)).partition { it.id in phoneChoices } }
    Group {
        on.forEach { ability ->
            item { AgentAbilityRow(app, connection, ability, isPhoneOn = true, isUsable = true, stringResource(ability.title), settings?.let { toCannotActLine(ability, it) }, tick, resumed, asker, phoneSwitches) }
        }
        off.forEach { ability ->
            val isUsable = Abilities.toStatus(facts, isChosen = false, ability).canBeSwitched(isOn = false)
            item { AgentAbilityRow(app, connection, ability, isPhoneOn = false, isUsable, stringResource(ability.title), stringResource(R.string.abilities_off_on_this_phone), tick, resumed, asker, phoneSwitches) }
        }
    }
}

@Composable
internal fun AbilityAgents(
    app: BrokerApp,
    ability: Abilities.Ability,
    isPhoneOn: Boolean,
    isUsable: Boolean,
    agents: List<OwnerPermissions.Agent>,
    tick: Long,
    resumed: Int,
    asker: PermissionAsker,
    phoneSwitches: PhoneAbilitySwitches,
    agentId: String? = null,
) {
    if (agents.isEmpty()) return
    SectionLabel(stringResource(R.string.abilities_agents))
    Group {
        agents.sortedBy { it.connection.id != agentId }.forEach { (connection, record) ->
            item {
                AgentAbilityRow(app, connection, ability, isPhoneOn, isUsable, connection.name, toCannotActLine(ability, record.settings) ?: ModeText.toTitle(record.view), tick, resumed, asker, phoneSwitches)
            }
        }
    }
}

@Composable
internal fun toCannotActLine(ability: Abilities.Ability, settings: AgentSettings): String? =
    ability.cannotAct?.takeUnless { settings.canAct }?.let { stringResource(it, ModeText.toAccessName(settings)) }

@Composable
private fun AgentAbilityRow(
    app: BrokerApp,
    connection: Connection,
    ability: Abilities.Ability,
    isPhoneOn: Boolean,
    isUsable: Boolean,
    title: String,
    subtitle: String?,
    tick: Long,
    resumed: Int,
    asker: PermissionAsker,
    phoneSwitches: PhoneAbilitySwitches,
) {
    val isOn = remember(connection.id, ability.id, isPhoneOn, tick, resumed) {
        AbilityChoice.build(isPhoneOn, app.prefs.isAgentAbilityOn(connection.id, ability.id)).isOn
    }
    ListRow(title, subtitle = subtitle, singleLineSubtitle = true, enabled = isUsable, trailing = Trailing.Switch(isOn) { want ->
        if (isPhoneOn) asker.askAgentAbility(connection.id, connection.name, AgentAbilityChange(ability.id, want))
        else phoneSwitches.askToShareWith(ability.id, connection.id)
    })
}

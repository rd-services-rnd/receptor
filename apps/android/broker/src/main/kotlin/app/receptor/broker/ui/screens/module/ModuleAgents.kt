package app.receptor.broker.ui.screens.module

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.rememberPermissionAsker
import app.receptor.broker.ui.screens.abilities.rememberRiskTurnOn
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.abilities.AbilityId
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.RiskyShare

internal fun Standard.findSharedAbility(): AbilityId? = when (this) {
    Standard.SCREEN -> AbilityId.SCREEN
    Standard.TEXTS -> AbilityId.MESSAGES
    Standard.PLACES -> AbilityId.LOCATION
    Standard.CODE, Standard.SCREEN_PIN -> null
}

@Composable
internal fun ModuleAgents(app: BrokerApp, nav: Nav, serving: List<Standard>, tick: Long) {
    val resumed = rememberResumeCount()
    val agents = remember(tick, resumed) { OwnerPermissions.listAgents(app) }
    val shared = serving.mapNotNull { it.findSharedAbility() }.mapNotNull { Abilities.find(it, app.features) }
    val listsAgents = agents.isNotEmpty() && (Standard.CODE in serving || Standard.SCREEN_PIN in serving)
    if (shared.isEmpty() && !listsAgents) return
    val canUnlock = Standard.SCREEN_PIN in serving
    val isUnlockOn = remember(tick) { Risks.isSwitchedOn(app, Risks.Switch.UNLOCK_PIN) }
    val turnOnForPhone = rememberRiskTurnOn(app, rememberPermissionAsker(app), tick)
    SectionLabel(stringResource(R.string.modules_agents))
    Group {
        shared.forEach { ability ->
            item {
                val names = agents.map { it.connection }.filter { app.prefs.isAgentAbilityOn(it.id, ability.id) }.map { it.name }
                SharedAbilityRow(stringResource(ability.title), app.prefs.isAbilityOn(ability.id), names) { nav.push(Route.Ability(ability.id)) }
            }
        }
        if (listsAgents) agents.forEach { agent ->
            val (connection, record) = agent
            item {
                val value = if (canUnlock) toUnlockLabel(RiskyAbilityId.UNLOCK_PIN in record.settings.riskyAbilities, isUnlockOn)
                else if (record.settings.code.runsCode) R.string.common_on else R.string.common_off
                val sharesUnlock = canUnlock && !isUnlockOn && RiskyShare.findUse(RiskyAbilityId.UNLOCK_PIN, connection.kind, record) != null
                ListRow(connection.name, value = stringResource(value), onClick = {
                    if (sharesUnlock) turnOnForPhone(RiskyAbilityId.UNLOCK_PIN, agent) else nav.push(Route.Mode(connection.id))
                })
            }
        }
    }
}

@StringRes
internal fun toUnlockLabel(isGiven: Boolean, isOnForPhone: Boolean): Int = when {
    !isGiven -> R.string.common_off
    isOnForPhone -> R.string.modules_can_unlock
    else -> R.string.abilities_off_on_this_phone
}

@Composable
internal fun SharedAbilityRow(title: String, isOn: Boolean, names: List<String>, onOpen: () -> Unit) = ListRow(
    stringResource(R.string.modules_use_ability, title),
    subtitle = when {
        !isOn -> stringResource(R.string.modules_ability_off)
        names.isEmpty() -> stringResource(R.string.abilities_no_agents)
        else -> names.joinToString()
    },
    value = if (isOn) stringResource(R.string.common_on) else stringResource(R.string.common_off),
    onClick = onOpen,
)

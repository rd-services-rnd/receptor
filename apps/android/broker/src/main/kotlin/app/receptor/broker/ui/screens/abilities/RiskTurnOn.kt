package app.receptor.broker.ui.screens.abilities

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.modules.ModuleCandidate
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.PermissionAsker
import app.receptor.broker.ui.screens.buildShareChoices
import app.receptor.broker.ui.screens.buildStartingChoices
import receptor.core.modules.DeclaredSwitch
import receptor.core.modules.ModuleInterface
import receptor.core.policy.PhoneSwitchChange
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.RiskyShare
import receptor.core.policy.RiskyShareChoice

private data class ModuleSwitch(val candidate: ModuleCandidate, val declared: DeclaredSwitch)

private fun findModuleSwitch(app: BrokerApp, ability: RiskyAbilityId): ModuleSwitch? = app.modules.listInstalled().firstNotNullOfOrNull { module ->
    module.listApprovedSwitches().firstOrNull { it.ability == ability }?.let { ModuleSwitch(module.candidate, it) }
}

internal data class RiskSharer(val agent: OwnerPermissions.Agent, val use: RiskyShare.Use)

private fun listSharers(app: BrokerApp, ability: RiskyAbilityId, openedFor: String?, openedForModeKey: String?): List<RiskSharer> {
    if (!app.features.canAgentsUseRiskyAbilities) return emptyList()
    return OwnerPermissions.listAgents(app).mapNotNull { agent ->
        val modeKey = openedForModeKey.takeIf { agent.connection.id == openedFor }
        RiskyShare.findUse(ability, agent.connection.kind, agent.record, modeKey)?.let { RiskSharer(agent, it) }
    }
}

@Composable
internal fun rememberRiskTurnOn(
    app: BrokerApp,
    asker: PermissionAsker,
    tick: Long,
    pinEntry: LockScreenPinEntry = rememberLockScreenPinEntry(app),
): (RiskyAbilityId, OwnerPermissions.Agent?) -> Unit {
    var opened by rememberSaveable { mutableStateOf<RiskyAbilityId?>(null) }
    var openedFor by rememberSaveable { mutableStateOf<String?>(null) }
    var openedForModeKey by rememberSaveable { mutableStateOf<String?>(null) }
    opened?.let { ability ->
        val risk = remember(ability) { Risks.Switch.entries.first { it.ability == ability } }
        val isOn = remember(tick, ability) { Risks.isSwitchedOn(app, risk) }
        val moduleSwitch = remember(tick, ability) { findModuleSwitch(app, ability) }
        val openedSwitch = remember(ability) { moduleSwitch }
        val isStale = isOn || moduleSwitch != openedSwitch
        LaunchedEffect(isStale) { if (isStale) opened = null }
        val sharers = remember(tick, ability, openedFor, openedForModeKey) { listSharers(app, ability, openedFor, openedForModeKey) }
        val records = sharers.filter { it.use == RiskyShare.Use.CHOSEN_BY_OWNER }.associate { it.agent.connection.id to it.agent.record }
        var ownerChoices by rememberSaveable(ability, openedFor) { mutableStateOf(HashMap(buildStartingChoices(openedFor))) }
        val choices = buildShareChoices(records.keys.toList(), ownerChoices) { ability in records.getValue(it).settings.riskyAbilities }
        val needsPin = risk == Risks.Switch.UNLOCK_PIN
        val pinInterface = ModuleInterface.Standard.SCREEN_PIN.version
        val pinProvider = if (needsPin) app.modules.findProvider(pinInterface) else null
        if (!isStale) RiskTurnOnSheet(
            risk, sharers, choices,
            onChoose = { connectionId, isChosen -> ownerChoices = HashMap(ownerChoices + (connectionId to isChosen)) },
            needsPin = needsPin,
            isEnabled = !needsPin || pinProvider != null,
            onDismiss = { opened = null },
        ) {
            asker.askPhoneSwitch(
                PhoneSwitchChange.SetRisky(ability, true),
                saveFirst = {
                    (openedSwitch == null || app.modules.isCurrentProvider(openedSwitch.candidate, openedSwitch.declared.label.target)) &&
                        (!needsPin || pinProvider == app.modules.findProvider(pinInterface))
                },
                agentChoices = choices.mapValues { (id, isChosen) -> RiskyShareChoice(records.getValue(id).view.key, isChosen) },
                onApplied = {
                    opened = null
                    pinProvider?.let(pinEntry::openAfterTurningOn)
                },
            )
        }
    }
    return { ability, agent ->
        openedFor = agent?.connection?.id
        openedForModeKey = agent?.record?.view?.key
        opened = ability
    }
}

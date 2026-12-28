package app.receptor.broker.abilities

import app.receptor.broker.agents.OwnerConfirmation
import receptor.core.abilities.AbilityId
import receptor.core.audit.AgentAuditDetail
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.auth.Connection
import receptor.core.features.Features
import receptor.core.policy.AgentAbilityChange
import receptor.core.policy.PhoneSwitchChange

class AbilitySwitches(
    private val saveSwitch: (AbilityId, Boolean) -> Unit,
    private val getFeatures: () -> Features,
    private val record: (AuditAction, String) -> Unit,
) {
    fun saveAndRecord(change: PhoneSwitchChange.SetAbility) {
        saveSwitch(change.ability, change.isOn)
        record(toAction(change.isOn), Abilities.getName(change.ability, getFeatures()))
    }

    internal sealed interface Selection {
        val abilities: Set<AbilityId>

        data class PhoneOnly(override val abilities: Set<AbilityId>) : Selection

        data class Share(val ability: AbilityId, val agentChoices: Map<String, Boolean>) : Selection {
            override val abilities = setOf(ability)
        }
    }

    internal fun askToEnable(
        selection: Selection,
        owner: OwnerConfirmation,
        transaction: (() -> Boolean) -> Boolean,
        isPhoneOn: (AbilityId) -> Boolean,
        isAgentOn: (String, AbilityId) -> Boolean,
        listConnections: () -> List<Connection>,
        saveAgentSwitch: (String, AbilityId, Boolean) -> Unit,
        onApplied: () -> Unit,
    ) {
        if (selection.abilities.isEmpty() || selection is Selection.Share && isPhoneOn(selection.ability)) return
        owner.askFingerprint {
            val applied = transaction {
                val switchedOn = selection.abilities.filterNot(isPhoneOn)
                switchedOn.forEach { saveAndRecord(PhoneSwitchChange.SetAbility(it, true)) }
                if (switchedOn.isNotEmpty() && selection is Selection.Share) {
                    listConnections().forEach { agent ->
                        val wasOn = isAgentOn(agent.id, selection.ability)
                        val isOn = selection.agentChoices[agent.id] == true
                        saveAgentSwitch(agent.id, selection.ability, isOn)
                        if (isOn != wasOn) recordAgentChange(agent.name, AgentAbilityChange(selection.ability, isOn), getFeatures(), record)
                    }
                }
                switchedOn.isNotEmpty()
            }
            if (applied || selection is Selection.PhoneOnly) onApplied()
        }
    }

    companion object {
        fun askAgent(
            agentName: String,
            change: AgentAbilityChange,
            owner: OwnerConfirmation,
            saveIfChanged: () -> Boolean,
            getFeatures: () -> Features,
            record: (String, AuditAction, String) -> Unit,
        ) {
            val apply = {
                if (saveIfChanged()) {
                    recordAgentChange(agentName, change, getFeatures()) { action, detail -> record(AuditActor.OWNER, action, detail) }
                }
            }
            if (change.needsFingerprint) owner.askFingerprint(apply) else apply()
        }

        internal fun recordAgentChange(
            agentName: String,
            change: AgentAbilityChange,
            features: Features,
            record: (AuditAction, String) -> Unit,
        ) {
            val abilityName = Abilities.getName(change.ability, features)
            record(toAction(change.isOn), AgentAuditDetail(agentName, abilityName).toStored())
        }

        private fun toAction(isOn: Boolean) = if (isOn) AuditAction.ABILITY_ON else AuditAction.ABILITY_OFF
    }
}

package app.receptor.broker.abilities

import app.receptor.broker.agents.FingerprintConfirmation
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

        fun findAgentChoice(agentId: String, isNewOnPhone: Boolean): Boolean?

        data class PhoneOnly(override val abilities: Set<AbilityId>) : Selection {
            override fun findAgentChoice(agentId: String, isNewOnPhone: Boolean): Boolean? = null
        }

        data class Share(val ability: AbilityId, val agentChoices: Map<String, Boolean>) : Selection {
            override val abilities = setOf(ability)

            override fun findAgentChoice(agentId: String, isNewOnPhone: Boolean): Boolean? = if (isNewOnPhone) agentChoices[agentId] == true else null
        }

        data class ForAgent(override val abilities: Set<AbilityId>, val connectionId: String) : Selection {
            override fun findAgentChoice(agentId: String, isNewOnPhone: Boolean): Boolean? = when {
                agentId == connectionId -> true
                isNewOnPhone -> false
                else -> null
            }
        }
    }

    internal fun askToEnable(
        selection: Selection,
        owner: FingerprintConfirmation,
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
                val agents = listConnections()
                if (selection is Selection.ForAgent && agents.none { it.id == selection.connectionId }) return@transaction false
                val switchedOn = selection.abilities.filterNot(isPhoneOn)
                switchedOn.forEach { saveAndRecord(PhoneSwitchChange.SetAbility(it, true)) }
                for (ability in selection.abilities) for (agent in agents) {
                    val isOn = selection.findAgentChoice(agent.id, isNewOnPhone = ability in switchedOn) ?: continue
                    val wasOn = isAgentOn(agent.id, ability)
                    saveAgentSwitch(agent.id, ability, isOn)
                    if (isOn != wasOn) recordAgentChange(agent.name, AgentAbilityChange(ability, isOn), getFeatures(), record)
                }
                switchedOn.isNotEmpty() || selection is Selection.ForAgent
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

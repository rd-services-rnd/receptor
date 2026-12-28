package app.receptor.broker.agents

import receptor.core.policy.AgentChange
import receptor.core.policy.AgentRecord
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.RiskyShare
import receptor.core.policy.RiskyShareChoice

internal class RiskySharing(
    private val listAgents: () -> List<OwnerPermissions.Agent>,
    private val saveIfUnchanged: (connectionId: String, before: AgentRecord, after: AgentRecord) -> Boolean,
    private val record: (AgentSettingRecord) -> Unit,
    private val onSaved: (connectionId: String) -> Unit,
) {
    fun saveAndRecord(ability: RiskyAbilityId, choices: Map<String, RiskyShareChoice>) {
        listAgents().forEach { (connection, before) ->
            val choice = choices[connection.id] ?: return@forEach
            val plan = RiskyShare.findPlan(ability, choice, before) ?: return@forEach
            if (!saveIfUnchanged(connection.id, before, plan.after)) return@forEach
            AgentSettingRecords.list(connection.name, AgentChange.SetRiskyAbility(ability, choice.isOn), plan).forEach(record)
            onSaved(connection.id)
        }
    }
}

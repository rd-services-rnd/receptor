package receptor.core.policy

import receptor.core.auth.ConnectionKind

data class RiskyShareChoice(val modeKey: String, val isOn: Boolean)

object RiskyShare {
    enum class Use { CHOSEN_BY_OWNER, GIVEN_BY_MODE }

    fun findUse(ability: RiskyAbilityId, kind: ConnectionKind, record: AgentRecord, openedForModeKey: String? = null): Use? {
        val isNamed = record.view is ModeView.Named
        if (isNamed && ability in record.settings.riskyAbilities) return Use.GIVEN_BY_MODE
        if (isNamed && record.view.key != openedForModeKey) return null
        val withAbility = AgentChange.SetRiskyAbility(ability, isOn = true).plan(record).after
        return Use.CHOSEN_BY_OWNER.takeIf { kind.permits(withAbility.settings) }
    }

    fun findPlan(ability: RiskyAbilityId, choice: RiskyShareChoice, record: AgentRecord): AgentPlan? {
        if (record.view.key != choice.modeKey) return null
        if (record.view is ModeView.Named && !choice.isOn) return null
        return AgentChange.SetRiskyAbility(ability, choice.isOn).plan(record).takeIf { it.isChange }
    }
}

package receptor.core.policy

import receptor.core.abilities.AbilityId

data class AgentAbilityChange(val ability: AbilityId, val isOn: Boolean) {
    val needsFingerprint: Boolean get() = isOn
}

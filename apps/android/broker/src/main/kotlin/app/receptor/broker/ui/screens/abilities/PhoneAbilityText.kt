package app.receptor.broker.ui.screens.abilities

import app.receptor.broker.abilities.AbilityStatusText
import app.receptor.broker.R
import receptor.core.abilities.AbilityStatus

internal data class PhoneAbilityText(val line: String, val needsAccess: Boolean = false) {
    companion object {
        fun build(
            status: AbilityStatus,
            agentCount: Int,
            enabledNames: List<String>,
            getText: (Int, List<Any>) -> String,
        ): PhoneAbilityText = when {
            !status.isUsable || status.hasAccessLeft -> PhoneAbilityText(
                getText(AbilityStatusText.toLabel(status), emptyList()),
                needsAccess = status.canAskForAccess,
            )
            enabledNames.isEmpty() -> PhoneAbilityText(getText(R.string.abilities_no_agents, emptyList()))
            enabledNames.size < agentCount || agentCount == 1 -> PhoneAbilityText(enabledNames.joinToString())
            else -> PhoneAbilityText(getText(R.string.abilities_all_agents, listOf(agentCount)))
        }
    }
}

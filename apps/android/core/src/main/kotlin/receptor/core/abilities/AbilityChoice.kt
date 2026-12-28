package receptor.core.abilities

import receptor.core.cli.Reason
import receptor.core.cli.Reasons

enum class AbilityChoice(val blockingSwitch: AbilitySwitch?) {
    PHONE_OFF(AbilitySwitch.PHONE),
    AGENT_OFF(AbilitySwitch.AGENT),
    ON(null),
    ;

    val isOn: Boolean get() = this == ON

    fun toRefusal(ability: String, agent: String, owner: String) = when (this) {
        PHONE_OFF -> Reasons.fail(Reason.ABILITY_OFF, "$ability is off.",
            "$owner can turn it on in Receptor, under Abilities, $ability. Receptor has shown them that you tried.", blockingSwitch)
        AGENT_OFF -> Reasons.fail(Reason.ABILITY_OFF, "$ability is off for $agent.",
            "$owner can turn it on in Receptor, on $agent's page.", blockingSwitch)
        ON -> null
    }

    companion object {
        fun build(isPhoneOn: Boolean, isAgentOn: Boolean): AbilityChoice = when {
            !isPhoneOn -> PHONE_OFF
            !isAgentOn -> AGENT_OFF
            else -> ON
        }
    }
}

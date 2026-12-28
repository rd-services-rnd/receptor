package receptor.core.policy

import receptor.core.abilities.AbilityId

sealed interface PhoneSwitchChange {
    val isOn: Boolean

    val needsFingerprint: Boolean get() = isOn

    data class SetAbility(val ability: AbilityId, override val isOn: Boolean) : PhoneSwitchChange

    data class SetRisky(val ability: RiskyAbilityId, override val isOn: Boolean) : PhoneSwitchChange
}

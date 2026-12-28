package receptor.core.activity

import receptor.core.abilities.AbilityChoice
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilitySwitch
import receptor.core.cli.Reason
import receptor.core.net.EgressBlockReason
import receptor.core.net.SitePattern

sealed interface Fix {
    data class Review(val requestId: String) : Fix
    sealed interface AbilityOff : Fix
    data class TurnOnPhoneAbility(val ability: AbilityId) : AbilityOff
    data class TurnOnAgentAbility(val ability: AbilityId, val connectionId: String) : AbilityOff
    data class AllowAndroidAccess(val ability: AbilityId) : Fix
    data class ChangeMode(val connectionId: String) : Fix
    data object AddToPeople : Fix
    data class AllowSite(val pattern: SitePattern) : Fix
}

fun findSiteFix(pattern: SitePattern?, reason: EgressBlockReason?, allowedSites: List<SitePattern>): Fix.AllowSite? {
    if (pattern == null || reason?.canOfferAllowFix != true) return null
    val targetPort = pattern.port ?: 443
    return if (allowedSites.any { it.matches(pattern.host, targetPort) }) null else Fix.AllowSite(pattern)
}

fun findFix(
    requestId: String?,
    reason: Reason?,
    actor: String,
    ability: AbilityId?,
    blockingAbilitySwitch: AbilitySwitch?,
    isPhoneAbilityOn: (AbilityId) -> Boolean,
    findAgentAbilityOn: (String, AbilityId) -> Boolean?,
    findAgentCanAct: (String) -> Boolean?,
): Fix? {
    if (requestId != null) return Fix.Review(requestId)
    return when (reason) {
        Reason.ABILITY_OFF -> {
            if (ability == null) return null
            val current = AbilityChoice.build(isPhoneAbilityOn(ability), findAgentAbilityOn(actor, ability) != false)
            when {
                blockingAbilitySwitch == null -> if (current.isOn) Fix.AllowAndroidAccess(ability) else null
                current.blockingSwitch == blockingAbilitySwitch -> findAbilityFix(current, ability, actor)
                else -> null
            }
        }
        Reason.READ_ONLY -> if (findAgentCanAct(actor) == false) Fix.ChangeMode(actor) else null
        Reason.NOT_IN_PEOPLE -> if (isPhoneAbilityOn(AbilityId.MESSAGES)) Fix.AddToPeople else null
        else -> null
    }
}

fun findAbilityFix(choice: AbilityChoice, ability: AbilityId, connectionId: String): Fix.AbilityOff? = when (choice) {
    AbilityChoice.PHONE_OFF -> Fix.TurnOnPhoneAbility(ability)
    AbilityChoice.AGENT_OFF -> Fix.TurnOnAgentAbility(ability, connectionId)
    AbilityChoice.ON -> null
}

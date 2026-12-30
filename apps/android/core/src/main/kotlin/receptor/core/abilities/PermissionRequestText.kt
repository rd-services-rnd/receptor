package receptor.core.abilities

import receptor.core.approval.OwnerRequestRefusals
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.UsageException

object PermissionRequestText {
    const val MISSING_WHY = "Say what you need it for with --why, for example \"to see which apps you've stopped using\"."

    const val HOW_TO_ASK = "To ask for another, run receptor perms request <ability> --why \"<what you need it for>\"."

    fun toAskHint(ability: AbilityId): String = "To ask for it, run receptor perms request ${ability.key} --why \"<what you need it for>\"."

    fun buildDeclined(owner: String, declined: PermissionRequestDecision.Declined): CommandFailure =
        if (declined.notAsked.isEmpty()) OwnerRequestRefusals.buildDeclined("$owner didn't turn that on.")
        else Reasons.fail(
            Reason.DECLINED,
            "$owner wasn't asked about ${toKeys(declined.notAsked)}. An earlier request, for ${toKeys(declined.turnedDown)}, was turned down, so asking for abilities is paused for up to an hour.",
            "Carry on without it, and don't ask for another ability for an hour. $owner can turn it on in Receptor, under Abilities or on this agent's page.",
        )

    private fun toKeys(abilities: Set<AbilityId>) = abilities.joinToString(", ") { it.key }

    fun buildNotOnThisPhone(ability: AbilityId): CommandFailure =
        Reasons.fail(Reason.UNAVAILABLE, "This phone doesn't have ${ability.key}.", "Run receptor perms to see what it has.")

    fun buildUnknown(key: String) = UsageException("There's no ability called '$key'. Use ${AbilityId.entries.joinToString(", ") { it.key }}.")

    fun buildNoneNamed() = UsageException("Name an ability: ${AbilityId.entries.joinToString(", ") { it.key }}.")

    fun buildTooMany() = UsageException("Ask for up to ${PermissionRequest.MAX_ABILITIES} abilities at once.")
}

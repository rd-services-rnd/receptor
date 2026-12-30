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

    fun buildDeclined(owner: String, notAsked: Set<AbilityId>): CommandFailure =
        if (notAsked.isEmpty()) OwnerRequestRefusals.buildDeclined("$owner didn't turn that on.")
        else OwnerRequestRefusals.buildPaused("$owner wasn't asked about ${notAsked.joinToString(", ") { it.key }}.", "$owner can turn it on in Receptor, under Abilities or on this agent's page.")

    fun buildNotOnThisPhone(ability: AbilityId): CommandFailure =
        Reasons.fail(Reason.UNAVAILABLE, "This phone doesn't have ${ability.key}.", "Run receptor perms to see what it has.")

    fun buildUnknown(key: String) = UsageException("There's no ability called '$key'. Use ${AbilityId.entries.joinToString(", ") { it.key }}.")

    fun buildNoneNamed() = UsageException("Name an ability: ${AbilityId.entries.joinToString(", ") { it.key }}.")

    fun buildTooMany() = UsageException("Ask for up to ${PermissionRequest.MAX_ABILITIES} abilities at once.")
}

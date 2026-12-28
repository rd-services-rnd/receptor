package receptor.core.changes

import kotlinx.serialization.json.JsonObject
import receptor.core.cli.CommandFailure
import receptor.core.cli.Description
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

class PreparedChange(
    val description: Description,
    val itemName: String,
    val approvedState: String,
    val commit: () -> JsonObject,
)

internal object ChangeCheck {
    fun <T> requireSame(current: T?, approved: T, noun: String): T {
        if (current == null) throw Reasons.fail(Reason.NOT_FOUND, "The $noun is no longer there. Nothing was done.")
        if (current != approved) {
            throw Reasons.fail(Reason.FAILED, "The $noun changed while the owner was asked. Nothing was done.", "Read it again, then ask again.")
        }
        return current
    }

    fun buildMissing(noun: String, id: Long, hint: String): CommandFailure = Reasons.fail(Reason.NOT_FOUND, "No $noun with id $id.", hint)

    fun buildNothingToChange(noun: String): CommandFailure = Reasons.fail(Reason.FAILED, "The $noun already has those values. Nothing was done.")

    fun buildUnchangeable(noun: String): CommandFailure = Reasons.fail(Reason.UNAVAILABLE, "That $noun can't be changed on this phone.")
}

internal fun listFacts(vararg facts: Pair<String, String>): List<Pair<String, String>> = facts.filter { it.second.isNotEmpty() }

internal fun listChanges(vararg changes: Triple<String, String, String>): List<Pair<String, String>> =
    changes.filter { (_, before, after) -> before != after }.map { (label, before, after) -> label to ItemText.toShownChange(before, after) }

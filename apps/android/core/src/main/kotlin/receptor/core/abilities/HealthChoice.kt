package receptor.core.abilities

object HealthChoice {
    fun listUsable(chosen: Set<String>, held: Set<String>): Set<String> = chosen intersect held

    fun hasAccess(chosen: Set<String>, held: Set<String>): Boolean = listUsable(chosen, held).isNotEmpty()

    fun listExtra(chosen: Set<String>, held: Set<String>): Set<String> = held - chosen

    fun toChosenAfterAskingFor(previous: Set<String>, result: Set<String>): Set<String> = previous + result

    fun toChosenAfterChooser(previous: Set<String>, result: Set<String>, held: Set<String>): Set<String> = when {
        result.isNotEmpty() -> result
        held.isEmpty() -> emptySet()
        else -> previous
    }
}

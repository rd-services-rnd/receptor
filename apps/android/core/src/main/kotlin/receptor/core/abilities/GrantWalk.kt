package receptor.core.abilities

sealed interface GrantWalk {
    val seen: Set<GrantKind>

    data class AtStep(val step: GrantStep, val position: Int, val total: Int, override val seen: Set<GrantKind>) : GrantWalk

    data class Checking(override val seen: Set<GrantKind>) : GrantWalk

    data class Done(override val seen: Set<GrantKind>) : GrantWalk

    companion object {
        fun build(plan: List<GrantStep>, seen: Set<GrantKind>, skipped: Set<GrantKind>, isChecking: Boolean): GrantWalk {
            val planned = plan.map { it.kind }.toSet()
            val everSeen = seen + planned
            val step = plan.firstOrNull { it.kind !in skipped } ?: return if (isChecking) Checking(everSeen) else Done(everSeen)
            val handled = everSeen.count { it !in planned || it in skipped }
            return AtStep(step, handled + 1, everSeen.size, everSeen)
        }

        fun isAllSet(chosenStatuses: List<AbilityStatus>): Boolean = chosenStatuses.none { it.hasAccessLeft }
    }
}

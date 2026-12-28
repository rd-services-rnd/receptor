package receptor.core.abilities

object GrantPlanner {
    fun plan(abilities: List<List<GrantPart>>, isShellInstalled: Boolean, sdkLevel: Int): List<GrantStep> =
        planSteps(abilities.map(GrantPart::listAskedTogether), isShellInstalled, sdkLevel)

    fun next(parts: List<GrantPart>, isShellInstalled: Boolean, sdkLevel: Int): NextGrant {
        plan(listOf(parts), isShellInstalled, sdkLevel).firstOrNull()?.let { return NextGrant.Ask(it) }
        if (isChecking(listOf(parts))) return NextGrant.Check
        val offered = planSteps(listOf(parts), isShellInstalled, sdkLevel).firstOrNull() ?: return NextGrant.Complete
        return NextGrant.Offer(offered)
    }

    fun isChecking(abilities: List<List<GrantPart>>): Boolean =
        abilities.any { parts -> GrantPart.listRequired(parts).any { it.grant == PartGrant.UNKNOWN } }

    private fun planSteps(abilities: List<List<GrantPart>>, isShellInstalled: Boolean, sdkLevel: Int): List<GrantStep> {
        val askable = abilities.flatMap { parts -> parts.filter { it.grant == PartGrant.MISSING && canAsk(it.kind, parts) } }
        return GrantKind.entries.mapNotNull { kind ->
            val wanted = askable.map { it.kind }.filter { it.toGrantKind(isShellInstalled) == kind }
            wanted.takeIf { it.isNotEmpty() }?.let { GrantStep.build(kind, it, sdkLevel) }
        }
    }

    private fun canAsk(kind: PartKind, siblings: List<GrantPart>): Boolean =
        kind != PartKind.BackgroundLocation || siblings.any { it.kind is PartKind.PreciseLocation && it.grant == PartGrant.GRANTED }
}

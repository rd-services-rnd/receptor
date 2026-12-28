package receptor.core.nav

data class NavEntry<R : Any>(
    val id: Long,
    val route: R,
) {
    fun toSavedStateKey(): String = id.toString()
}

data class NavStack<R : Any>(
    val root: R,
    val entries: List<NavEntry<R>>,
    val nextEntryId: Long,
    val isBack: Boolean = false,
    val grantWalkVisits: Int = 0,
    val androidAccessVisits: Int = 0,
    val removedEntryIds: List<Long> = emptyList(),
) {
    init {
        require(entries.isNotEmpty()) { "Navigation stack cannot be empty" }
        require(entries.first().route == root) { "Navigation stack root must match" }
        require(entries.all { it.id > 0L }) { "Navigation entry ids must be positive" }
        require(entries.map { it.id }.toSet().size == entries.size) { "Navigation entry ids must be unique" }
        require(nextEntryId > entries.maxOf { it.id }) { "Next navigation entry id must exceed existing ids" }
        require(grantWalkVisits >= 0 && androidAccessVisits >= 0) { "Visit counts cannot be negative" }
    }

    val currentEntry: NavEntry<R> get() = entries.last()
    val current: R get() = currentEntry.route
    val routes: List<R> get() = entries.map { it.route }
    val canPop: Boolean get() = entries.size > 1

    fun canSystemBack(isSetupDone: Boolean, isSetupRoute: (R) -> Boolean): Boolean =
        canPop && !(isSetupRoute(current) && !isSetupDone)

    fun push(route: R): NavStack<R> {
        if (current == route) return copy(isBack = false)
        return copy(
            entries = entries + NavEntry(nextEntryId, route),
            nextEntryId = nextEntryId + 1L,
            isBack = false,
        )
    }

    fun pop(): NavStack<R>? {
        if (!canPop) return null
        val popped = entries.last()
        return copy(
            entries = entries.dropLast(1),
            isBack = true,
            removedEntryIds = removedEntryIds + popped.id,
        )
    }

    fun replace(route: R): NavStack<R> {
        if (!canPop) return push(route)
        if (current == route) return copy(isBack = false)
        if (entries[entries.lastIndex - 1].route == route) return pop() ?: this
        val replaced = entries.last()
        return copy(
            entries = entries.dropLast(1) + NavEntry(nextEntryId, route),
            nextEntryId = nextEntryId + 1L,
            isBack = false,
            removedEntryIds = removedEntryIds + replaced.id,
        )
    }

    fun reset(route: R): NavStack<R> {
        val dropped = entries.drop(1).map { it.id }
        val keptRoot = entries.first()
        val updatedEntries = if (route == root) listOf(keptRoot) else listOf(keptRoot, NavEntry(nextEntryId, route))
        val updatedNextId = if (route == root) nextEntryId else nextEntryId + 1L
        return copy(
            entries = updatedEntries,
            nextEntryId = updatedNextId,
            isBack = false,
            removedEntryIds = removedEntryIds + dropped,
        )
    }

    fun popWhile(predicate: (R) -> Boolean): NavStack<R> {
        var cur = this
        while (cur.canPop && predicate(cur.current)) {
            cur = cur.pop() ?: break
        }
        return cur
    }

    fun popToLastOrPush(match: (R) -> Boolean, fallback: R): NavStack<R> {
        val index = entries.indexOfLast { match(it.route) }
        if (index < 0) return push(fallback)
        if (index == entries.lastIndex) return this
        val dropped = entries.subList(index + 1, entries.size).map { it.id }
        return copy(
            entries = entries.subList(0, index + 1),
            isBack = true,
            removedEntryIds = removedEntryIds + dropped,
        )
    }

    fun pushGrantWalk(isGrantWalk: (R) -> Boolean, createRoute: (Int) -> R): NavStack<R> {
        if (isGrantWalk(current)) return this
        val visit = grantWalkVisits + 1
        return push(createRoute(visit)).copy(grantWalkVisits = visit)
    }

    fun pushAndroidAccess(isAndroidAccess: (R) -> Boolean, createRoute: (Int) -> R): NavStack<R> {
        if (isAndroidAccess(current)) return this
        val visit = androidAccessVisits + 1
        return push(createRoute(visit)).copy(androidAccessVisits = visit)
    }

    fun drainRemovedEntryIds(): Pair<NavStack<R>, List<Long>> =
        if (removedEntryIds.isEmpty()) this to emptyList() else copy(removedEntryIds = emptyList()) to removedEntryIds

    companion object {
        fun <R : Any> initial(root: R): NavStack<R> = NavStack(
            root = root,
            entries = listOf(NavEntry(1L, root)),
            nextEntryId = 2L,
        )
    }
}

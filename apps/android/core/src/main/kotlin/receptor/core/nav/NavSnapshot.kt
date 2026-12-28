package receptor.core.nav

import kotlinx.serialization.Serializable
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson

@Serializable
data class NavEntryRecord(
    val id: Long,
    val route: String,
)

@Serializable
data class NavSnapshot(
    val entries: List<NavEntryRecord>,
    val nextEntryId: Long,
    val grantWalkVisits: Int = 0,
    val androidAccessVisits: Int = 0,
    val removedEntryIds: List<Long> = emptyList(),
) {
    fun toJson(): String = ReceptorJson.encodeToString(serializer(), this)

    fun <R : Any> toNavStack(
        root: R,
        decodeRoute: (String) -> R?,
        isValidState: (NavStack<R>) -> Boolean = { true },
    ): NavStack<R>? {
        if (entries.isEmpty()) return null
        if (entries.any { it.id <= 0L }) return null
        if (entries.map { it.id }.toSet().size != entries.size) return null
        val maxId = entries.maxOf { it.id }
        if (nextEntryId <= maxId) return null
        if (grantWalkVisits < 0 || androidAccessVisits < 0) return null
        if (removedEntryIds.any { it <= 0L }) return null
        val activeIds = entries.mapTo(HashSet()) { it.id }
        if (removedEntryIds.any { it in activeIds }) return null
        val decoded = entries.map { record ->
            val route = decodeRoute(record.route) ?: return null
            NavEntry(record.id, route)
        }
        if (decoded.first().route != root) return null
        val stack = NavStack(
            root = root,
            entries = decoded,
            nextEntryId = nextEntryId,
            isBack = false,
            grantWalkVisits = grantWalkVisits,
            androidAccessVisits = androidAccessVisits,
            removedEntryIds = removedEntryIds.distinct(),
        )
        return stack.takeIf(isValidState)
    }

    companion object {
        fun <R : Any> fromNavStack(stack: NavStack<R>, encodeRoute: (R) -> String): NavSnapshot = NavSnapshot(
            entries = stack.entries.map { NavEntryRecord(it.id, encodeRoute(it.route)) },
            nextEntryId = stack.nextEntryId,
            grantWalkVisits = stack.grantWalkVisits,
            androidAccessVisits = stack.androidAccessVisits,
            removedEntryIds = stack.removedEntryIds,
        )

        fun parse(raw: String?, recordFailure: FailureRecorder): NavSnapshot? {
            if (raw.isNullOrBlank()) return null
            val parsed = runCatching { ReceptorJson.decodeFromString(serializer(), raw) }.getOrNull()
            if (parsed == null) recordFailure("Invalid saved navigation snapshot")
            return parsed
        }
    }
}

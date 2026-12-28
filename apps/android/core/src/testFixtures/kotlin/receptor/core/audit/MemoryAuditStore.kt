package receptor.core.audit

class MemoryAuditStore : AuditStore {
    val entries = mutableListOf<AuditEntry>()
    @Synchronized override fun last() = entries.lastOrNull()
    @Synchronized override fun append(entry: AuditEntry) { entries += entry }
    @Synchronized override fun recent(limit: Int, actor: String?) =
        entries.asReversed().asSequence().filter { actor == null || it.actor == actor }.take(limit).toList()
    @Synchronized override fun forEachInOrder(block: (AuditEntry) -> Unit) = entries.toList().forEach(block)
    @Synchronized override fun first() = entries.firstOrNull()
    @Synchronized override fun listNewestBefore(cursor: ActivityCursor, limit: Int) = entries.asReversed().asSequence()
        .filter { cursor !is ActivityCursor.Before || it.seq < cursor.seq }.take(limit).toList()
    @Synchronized override fun listWithActions(actions: Set<String>) = entries.filter { it.action in actions }
    @Synchronized override fun listWithActionsSince(actions: Set<String>, sinceMs: Long) = entries.filter { it.action in actions && it.ts >= sinceMs }
}

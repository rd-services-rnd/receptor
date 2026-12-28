package receptor.core.audit

import kotlinx.serialization.Serializable
import receptor.core.policy.RiskyAbilityId
import receptor.core.prefs.StoredSwitch

@Serializable
data class ActivityPage(val entries: List<SyncedEntry>, val more: Boolean) {
    companion object {
        fun build(
            request: ActivityPageRequest,
            listNewestBefore: (ActivityCursor, Int) -> List<AuditEntry>,
            stored: Map<RiskyAbilityId, StoredSwitch>,
            riskEntries: List<AuditEntry>,
            isLogFromGenesis: Boolean,
            recordInputFailure: (String) -> Unit,
        ): ActivityPage {
            val shown = listShownNewestFirst(request.cursor, request.limit + 1, listNewestBefore)
            val page = shown.take(request.limit)
            val oldest = page.lastOrNull() ?: return ActivityPage(emptyList(), more = false)
            val start = SyncedAbilities.buildBefore(oldest.seq, SyncedAbilities.listMayBeOn(stored), riskEntries, isLogFromGenesis)
            return ActivityPage(SyncedEntry.toSyncedEntries(page, start, recordInputFailure).asReversed(), more = shown.size > request.limit)
        }

        private fun listShownNewestFirst(cursor: ActivityCursor, count: Int, listNewestBefore: (ActivityCursor, Int) -> List<AuditEntry>): List<AuditEntry> {
            fun listOlderBatch(batch: List<AuditEntry>): List<AuditEntry>? =
                batch.takeIf { it.size == count }?.let { listNewestBefore(ActivityCursor.Before(it.minOf(AuditEntry::seq)), count) }
            return generateSequence(listNewestBefore(cursor, count), ::listOlderBatch)
                .flatMap { batch -> batch.sortedByDescending(AuditEntry::seq) }
                .filterNot(ShownSystemAction::isHiddenFromOwner)
                .take(count)
                .toList()
        }
    }
}

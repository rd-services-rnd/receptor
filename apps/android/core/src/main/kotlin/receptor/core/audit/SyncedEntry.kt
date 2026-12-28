package receptor.core.audit

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.policy.Redact

@Serializable
sealed class SyncedEntry {
    abstract val seq: Long
    abstract val ts: Long
    abstract val action: String

    @Serializable
    @SerialName("time")
    data class ActionAndTime(override val seq: Long, override val ts: Long, override val action: String) : SyncedEntry()

    @Serializable
    @SerialName("connection")
    data class WithConnection(
        override val seq: Long,
        override val ts: Long,
        override val action: String,
        val connection: String,
    ) : SyncedEntry()

    @Serializable
    @SerialName("detail")
    data class WithDetail(
        override val seq: Long,
        override val ts: Long,
        override val action: String,
        val connection: String,
        val detail: String,
        val outcome: String,
    ) : SyncedEntry()

    companion object {
        fun toSyncedEntries(entries: List<AuditEntry>, start: SyncedAbilities, recordInputFailure: (String) -> Unit): List<SyncedEntry> {
            var abilities = start
            return entries.sortedBy { it.seq }.map { entry ->
                val synced = toSyncedEntry(entry, abilities, recordInputFailure)
                abilities = abilities.toStateAfter(entry)
                synced
            }
        }

        fun toSyncedEntry(entry: AuditEntry, abilities: SyncedAbilities, recordInputFailure: (String) -> Unit): SyncedEntry = when (SyncShare.find(entry.action)) {
            SyncShare.ACTION_AND_TIME -> ActionAndTime(entry.seq, entry.ts, entry.action)
            SyncShare.DETAIL -> toWithDetail(entry, entry.detail)
            SyncShare.COMMAND -> toCommandEntry(entry, abilities, recordInputFailure)
        }

        private fun toCommandEntry(entry: AuditEntry, abilities: SyncedAbilities, recordInputFailure: (String) -> Unit): SyncedEntry {
            if (abilities.hidesCommandDetail) return toWithConnection(entry)
            return when (val share = TypedCommandLine.toShare(entry, recordInputFailure)) {
                TypedCommandLine.Share.WholeDetail -> toWithDetail(entry, Redact.hideCodes(entry.detail))
                is TypedCommandLine.Share.LengthOnly -> toWithDetail(entry, Redact.hideCodes(share.line))
                TypedCommandLine.Share.ConnectionOnly -> toWithConnection(entry)
            }
        }

        private fun toWithConnection(entry: AuditEntry) = WithConnection(entry.seq, entry.ts, entry.action, entry.actor)

        private fun toWithDetail(entry: AuditEntry, detail: String) =
            WithDetail(entry.seq, entry.ts, entry.action, entry.actor, detail, entry.outcome)
    }
}

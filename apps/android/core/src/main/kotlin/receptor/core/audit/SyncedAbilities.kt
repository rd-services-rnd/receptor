package receptor.core.audit

import receptor.core.policy.RiskyAbilityId
import receptor.core.prefs.StoredSwitch

data class SyncedAbilities(val on: Set<RiskyAbilityId>, val hasUnreadableRisk: Boolean = false) {
    val hidesCommandDetail: Boolean get() = hasUnreadableRisk || on.any { it in HIDE_COMMAND_DETAIL }

    fun toStateAfter(entry: AuditEntry): SyncedAbilities = when (entry.action) {
        AuditAction.RISK_ON.key -> when (val detail = RiskAuditDetail.parse(entry.detail)) {
            is RiskAuditDetail.Known -> copy(on = on + detail.id)
            RiskAuditDetail.Unknown -> copy(hasUnreadableRisk = true)
        }
        AuditAction.RISK_OFF.key -> when (val detail = RiskAuditDetail.parse(entry.detail)) {
            is RiskAuditDetail.Known -> copy(on = on - detail.id)
            RiskAuditDetail.Unknown -> copy(hasUnreadableRisk = true)
        }
        else -> this
    }

    companion object {
        val HIDE_COMMAND_DETAIL = setOf(RiskyAbilityId.PASSWORDS, RiskyAbilityId.PASS_CODES, RiskyAbilityId.READ_CODES)

        val RISK_ACTIONS = setOf(AuditAction.RISK_ON.key, AuditAction.RISK_OFF.key)

        fun isRiskEntry(entry: AuditEntry): Boolean = entry.action in RISK_ACTIONS

        fun listMayBeOn(stored: Map<RiskyAbilityId, StoredSwitch>): Set<RiskyAbilityId> =
            stored.filterValues { it != StoredSwitch.OFF && it != StoredSwitch.ABSENT }.keys

        fun buildBefore(
            seq: Long,
            current: Set<RiskyAbilityId>,
            riskEntries: List<AuditEntry>,
            isLogFromGenesis: Boolean,
        ): SyncedAbilities {
            val parsed = riskEntries.filter(::isRiskEntry).sortedBy { it.seq }.map { it to RiskAuditDetail.parse(it.detail) }
            val hasUnreadableRisk = parsed.any { (entry, detail) -> detail == RiskAuditDetail.Unknown && mayHaveBeenOnBefore(seq, entry, isLogFromGenesis) }
            val known = parsed.mapNotNull { (entry, detail) -> (detail as? RiskAuditDetail.Known)?.let { entry to it.id } }
            val on = RiskyAbilityId.entries.filter { id ->
                val forId = known.filter { it.second == id }.map { it.first }
                isOnBefore(seq, forId, id in current, isLogFromGenesis)
            }.toSet()
            return SyncedAbilities(on, hasUnreadableRisk)
        }

        private fun mayHaveBeenOnBefore(seq: Long, unreadable: AuditEntry, isLogFromGenesis: Boolean): Boolean =
            unreadable.seq < seq || unreadable.action == AuditAction.RISK_OFF.key || !isLogFromGenesis

        private fun isOnBefore(seq: Long, entries: List<AuditEntry>, isOnNow: Boolean, isLogFromGenesis: Boolean): Boolean {
            val earlier = entries.lastOrNull { it.seq < seq }
            if (earlier != null) return earlier.action == AuditAction.RISK_ON.key
            val later = entries.firstOrNull() ?: return isOnNow
            return later.action == AuditAction.RISK_OFF.key || !isLogFromGenesis
        }
    }
}

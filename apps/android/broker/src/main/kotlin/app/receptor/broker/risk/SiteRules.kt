package app.receptor.broker.risk

import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.net.EgressBlockReason
import receptor.core.net.EgressDecision
import receptor.core.net.EgressVerdict
import receptor.core.net.SiteListEntry
import receptor.core.net.SitePattern
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.wire.EgressAskOutcome

object SiteRules {
    fun allow(app: BrokerApp, patterns: List<SitePattern>) {
        val changed = allow(
            transaction = app.auditedWrites::transaction,
            readAllowed = app.prefs::allowedSites,
            saveAllowed = app.prefs::saveAllowedSites,
            readBlocked = app.prefs::blockedSites,
            saveBlocked = app.prefs::saveBlockedSites,
            record = buildOwnerRecord(app),
            patterns = patterns,
        )
        if (changed) app.changed()
    }

    fun approveRequest(app: BrokerApp, connectionId: String, assignment: SandboxAssignment, request: EgressVerdict.Ask): EgressAskOutcome {
        val result = approveRequest(
            transaction = app.auditedWrites::transaction,
            readAllowed = app.prefs::allowedSites,
            saveAllowed = app.prefs::saveAllowedSites,
            readBlocked = app.prefs::blockedSites,
            saveBlocked = app.prefs::saveBlockedSites,
            record = buildOwnerRecord(app),
            pattern = request.suggested,
        ) { allowed, blocked ->
            when {
                app.access.isPaused() || app.agentPauses.isPaused(connectionId) -> EgressAskOutcome.PAUSED
                app.sandboxStore.find(connectionId) != assignment -> EgressAskOutcome.UNAVAILABLE
                OwnerPermissions.findAgent(app, connectionId)?.settings?.internet != InternetAccess.ALLOWED_SITES -> EgressAskOutcome.UNAVAILABLE
                else -> when (val verdict = EgressDecision.decide(InternetAccess.ALLOWED_SITES, allowed, blocked, request.host, request.port)) {
                    is EgressVerdict.Blocked -> if (verdict.reason == EgressBlockReason.ON_BLOCKED_LIST) EgressAskOutcome.BLOCKED_LIST else EgressAskOutcome.UNAVAILABLE
                    is EgressVerdict.Allowed, is EgressVerdict.Ask -> EgressAskOutcome.ALLOWED
                }
            }
        }
        if (result.changed) app.changed()
        return result.outcome
    }

    fun removeAllowed(app: BrokerApp, pattern: SitePattern) {
        val changed = removeAllowed(
            transaction = app.auditedWrites::transaction,
            readAllowed = app.prefs::allowedSites,
            saveAllowed = app.prefs::saveAllowedSites,
            record = buildOwnerRecord(app),
            pattern = pattern,
        )
        if (changed) app.changed()
    }

    fun block(app: BrokerApp, pattern: SitePattern) {
        val changed = block(
            transaction = app.auditedWrites::transaction,
            readAllowed = app.prefs::allowedSites,
            saveAllowed = app.prefs::saveAllowedSites,
            readBlocked = app.prefs::blockedSites,
            saveBlocked = app.prefs::saveBlockedSites,
            record = buildOwnerRecord(app),
            pattern = pattern,
        )
        if (changed) app.changed()
    }

    fun removeBlocked(app: BrokerApp, pattern: SitePattern) {
        val changed = removeBlocked(
            transaction = app.auditedWrites::transaction,
            readBlocked = app.prefs::blockedSites,
            saveBlocked = app.prefs::saveBlockedSites,
            record = buildOwnerRecord(app),
            pattern = pattern,
        )
        if (changed) app.changed()
    }

    private fun buildOwnerRecord(app: BrokerApp): (AuditAction, String) -> Unit = { action, detail -> app.audit.record(AuditActor.OWNER, action, detail) }

    fun needsFingerprintToUnblock(allowedSites: List<SitePattern>, pattern: SitePattern): Boolean =
        allowedSites.any(pattern::overlaps)

    internal data class AllowResult(val outcome: EgressAskOutcome, val changed: Boolean)

    internal fun allow(
        transaction: (() -> Boolean) -> Boolean,
        readAllowed: () -> List<SitePattern>,
        saveAllowed: (List<SitePattern>) -> Unit,
        readBlocked: () -> List<SitePattern>,
        saveBlocked: (List<SitePattern>) -> Unit,
        record: (AuditAction, String) -> Unit,
        patterns: List<SitePattern>,
    ): Boolean {
        if (patterns.isEmpty()) return false
        return transaction {
            allowSitesInTx(readAllowed(), readBlocked(), patterns, saveAllowed, saveBlocked, record)
        }
    }

    internal fun approveRequest(
        transaction: (() -> AllowResult) -> AllowResult,
        readAllowed: () -> List<SitePattern>,
        saveAllowed: (List<SitePattern>) -> Unit,
        readBlocked: () -> List<SitePattern>,
        saveBlocked: (List<SitePattern>) -> Unit,
        record: (AuditAction, String) -> Unit,
        pattern: SitePattern,
        checkRequest: (List<SitePattern>, List<SitePattern>) -> EgressAskOutcome,
    ): AllowResult = transaction {
        val allowed = readAllowed()
        val blocked = readBlocked()
        val outcome = checkRequest(allowed, blocked)
        if (outcome != EgressAskOutcome.ALLOWED) return@transaction AllowResult(outcome, changed = false)
        val changed = allowSitesInTx(allowed, blocked, listOf(pattern), saveAllowed, saveBlocked, record)
        AllowResult(EgressAskOutcome.ALLOWED, changed = changed)
    }

    private fun allowSitesInTx(
        allowed: List<SitePattern>,
        blocked: List<SitePattern>,
        patterns: List<SitePattern>,
        saveAllowed: (List<SitePattern>) -> Unit,
        saveBlocked: (List<SitePattern>) -> Unit,
        record: (AuditAction, String) -> Unit,
    ): Boolean {
        val added = mutableListOf<SitePattern>()
        val unblocked = mutableSetOf<String>()
        val events = mutableListOf<Pair<AuditAction, String>>()
        for (pattern in patterns.distinctBy { it.canonical }) {
            if (SiteListEntry.isAlreadyAllowed(allowed, blocked, pattern)) continue
            val wasAllowed = SiteListEntry.has(allowed, pattern)
            val wasBlocked = SiteListEntry.has(blocked, pattern)
            if (!wasAllowed) {
                added += pattern
                events += AuditAction.SITE_ALLOW to pattern.canonical
            }
            if (wasBlocked) {
                unblocked += pattern.canonical
                events += AuditAction.SITE_UNBLOCK to pattern.canonical
            }
        }
        if (added.isEmpty() && unblocked.isEmpty()) return false
        if (added.isNotEmpty()) saveAllowed(allowed + added)
        if (unblocked.isNotEmpty()) saveBlocked(blocked.filterNot { it.canonical in unblocked })
        events.forEach { (action, detail) -> record(action, detail) }
        return true
    }

    internal fun removeAllowed(
        transaction: (() -> Boolean) -> Boolean,
        readAllowed: () -> List<SitePattern>,
        saveAllowed: (List<SitePattern>) -> Unit,
        record: (AuditAction, String) -> Unit,
        pattern: SitePattern,
    ): Boolean = transaction {
        val allowed = readAllowed()
        val next = allowed.filterNot { it.canonical == pattern.canonical }
        if (next.size == allowed.size) return@transaction false
        saveAllowed(next)
        record(AuditAction.SITE_REMOVE, pattern.canonical)
        true
    }

    internal fun block(
        transaction: (() -> Boolean) -> Boolean,
        readAllowed: () -> List<SitePattern>,
        saveAllowed: (List<SitePattern>) -> Unit,
        readBlocked: () -> List<SitePattern>,
        saveBlocked: (List<SitePattern>) -> Unit,
        record: (AuditAction, String) -> Unit,
        pattern: SitePattern,
    ): Boolean = transaction {
        val allowed = readAllowed()
        val blocked = readBlocked()
        if (SiteListEntry.isAlreadyBlocked(allowed, blocked, pattern)) return@transaction false
        val wasBlocked = SiteListEntry.has(blocked, pattern)
        val wasAllowed = SiteListEntry.has(allowed, pattern)
        if (!wasBlocked) saveBlocked(blocked + pattern)
        if (wasAllowed) saveAllowed(allowed.filterNot { it.canonical == pattern.canonical })
        if (!wasBlocked) record(AuditAction.SITE_BLOCK, pattern.canonical)
        if (wasAllowed) record(AuditAction.SITE_REMOVE, pattern.canonical)
        true
    }

    internal fun removeBlocked(
        transaction: (() -> Boolean) -> Boolean,
        readBlocked: () -> List<SitePattern>,
        saveBlocked: (List<SitePattern>) -> Unit,
        record: (AuditAction, String) -> Unit,
        pattern: SitePattern,
    ): Boolean = transaction {
        val blocked = readBlocked()
        val next = blocked.filterNot { it.canonical == pattern.canonical }
        if (next.size == blocked.size) return@transaction false
        saveBlocked(next)
        record(AuditAction.SITE_UNBLOCK, pattern.canonical)
        true
    }
}

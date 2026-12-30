package receptor.core.auth

import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.Clock
import receptor.core.audit.AuditAction
import java.util.concurrent.ConcurrentHashMap

internal class PendingSignIns(
    private val clock: Clock,
    private val lock: Any,
    private val pollWaitMs: Long,
    private val log: (AuditAction, String, String) -> Unit,
) {
    private val byId = ConcurrentHashMap<String, PendingSignIn>()

    fun find(id: String): PendingSignIn? = byId[id]

    fun findReplacement(hash: String): SignInDecision? = byId.values.firstNotNullOfOrNull { pending ->
        pending.findDecision()?.takeIf { it.replacement?.code?.codeHash == hash }
    }

    fun findUnfinished(sinceMs: Long, isAwaited: (SignInPath) -> Boolean, findConnection: (id: String) -> Connection?): Connection? {
        val latest = byId.values.filter { it.info.createdAt >= sinceMs && isAwaited(it.info.path) }.maxByOrNull { it.info.createdAt }
        val approved = latest?.findDecision()?.takeIf { it.isExpired(clock.now()) }?.approved ?: return null
        val current = findConnection(approved.id) ?: return null
        val isFinished = current.grant == approved.grant && current.signedInAt != null
        return current.takeUnless { isFinished }
    }

    fun listAll(): Collection<PendingSignIn> = byId.values

    fun create(signIn: PendingSignIn) {
        byId[signIn.info.id] = signIn
    }

    fun deleteOver(now: Long) {
        byId.values.removeIf { it.isOver(now) }
    }

    fun isFullFor(source: SignInSource, now: Long) = PendingSignIn.isFullFor(source, byId.values, now)

    fun listClientIdsInUse(now: Long) = byId.values.filterNot { it.isAbandoned(now) }.map { it.info.clientId }

    suspend fun poll(id: String, issuer: String?): AuthorizeReply {
        val p = byId[id] ?: return AuthServer.pageError(EXPIRED)
        if (issuer != p.issuer && (issuer != null || p.source == SignInSource.PUBLIC)) return AuthServer.pageError(EXPIRED)
        p.findDecision()?.let { return handBack(p, it) }
        val now = clock.now()
        if (p.isApprovalExpired(now)) return expire(p)
        val waitMs = minOf(pollWaitMs, p.approvalDeadlineMs - now)
        if (waitMs > 0) {
            withTimeoutOrNull(waitMs) { p.awaitDecision() }?.let { return handBack(p, it) }
            if (p.isApprovalExpired(clock.now())) return expire(p)
        }
        return AuthorizeReply("pending", pendingId = id, clientName = p.info.clientName, matchNumber = p.info.numberToMatch?.answer)
    }

    private fun handBack(p: PendingSignIn, decision: SignInDecision): AuthorizeReply {
        if (decision.isExpired(clock.now())) {
            if (p.isOver(clock.now())) byId.remove(p.info.id, p)
            return AuthServer.pageError(EXPIRED)
        }
        if (p.markHandedBack()) {
            log(AuditAction.SIGNIN_HANDED_BACK, "${p.info.clientName}: the sign-in page picked up the answer", decision.outcome.auditValue)
        }
        return decision.reply
    }

    private fun expire(p: PendingSignIn): AuthorizeReply = synchronized(lock) {
        p.findDecision()?.let { return handBack(p, it) }
        byId.remove(p.info.id, p)
        p.buildDeniedReply("Not approved on the phone in time")
    }

    companion object {
        const val EXPIRED = "This sign-in has expired. Start again from your app."
    }
}

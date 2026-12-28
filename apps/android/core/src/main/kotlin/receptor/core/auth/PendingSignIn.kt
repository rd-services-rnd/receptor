package receptor.core.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import receptor.core.sha256Hex
import java.util.concurrent.atomic.AtomicBoolean

internal class PendingSignIn(
    val info: PendingAuthorization,
    val state: String?,
    val codeChallenge: String,
    val resource: String?,
    val issuer: String,
    val source: SignInSource,
) {
    val approvalDeadlineMs = info.approvalDeadlineMs ?: (info.createdAt + AuthServer.APPROVAL_TIMEOUT_MS)
    private val decision = CompletableDeferred<SignInDecision>()
    private val handedBack = AtomicBoolean(false)

    fun decide(decided: SignInDecision): Boolean = decision.complete(decided)

    fun isDecided() = decision.isCompleted

    @OptIn(ExperimentalCoroutinesApi::class)
    fun findDecision(): SignInDecision? = if (decision.isCompleted) decision.getCompleted() else null

    suspend fun awaitDecision(): SignInDecision = decision.await()

    fun markHandedBack(): Boolean = handedBack.compareAndSet(false, true)

    fun buildCodeReply(code: String) = AuthorizeReply("redirect", redirect = AuthServer.buildRedirect(info.redirectUri, buildMap {
        put("code", code)
        state?.let { put("state", it) }
        put("iss", issuer)
    }))

    fun buildCode(code: String, connection: Connection, expiresAtMs: Long) = AuthCode(
        codeHash = sha256Hex(code),
        connectionId = connection.id,
        clientId = connection.clientId,
        redirectUri = info.redirectUri,
        codeChallenge = codeChallenge,
        resource = resource,
        expiresAt = expiresAtMs,
    )

    fun buildDeniedReply(description: String) =
        AuthorizeReply("redirect", redirect = AuthServer.errorRedirect(info.redirectUri, "access_denied", description, state, issuer))

    fun isApprovalExpired(now: Long) = now >= approvalDeadlineMs
    fun isAwaitingOwner(now: Long) = !isDecided() && !isApprovalExpired(now)
    fun isAbandoned(now: Long) = now - info.createdAt > ABANDONED_AFTER_MS
    fun isOver(now: Long) = isApprovalExpired(now) && (findDecision()?.isExpired(now) ?: isAbandoned(now))

    companion object {
        const val MAX_WAITING = 6
        const val MAX_WAITING_PER_SOURCE = 2
        const val ABANDONED_AFTER_MS = 2 * AuthServer.APPROVAL_TIMEOUT_MS

        fun isFullFor(source: SignInSource, all: Collection<PendingSignIn>, now: Long): Boolean {
            val awaiting = all.filter { it.isAwaitingOwner(now) }
            return awaiting.size >= MAX_WAITING || awaiting.count { it.source == source } >= MAX_WAITING_PER_SOURCE
        }
    }
}

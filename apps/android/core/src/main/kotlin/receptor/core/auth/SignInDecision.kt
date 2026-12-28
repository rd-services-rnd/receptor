package receptor.core.auth

internal class StagedReplacement(val code: AuthCode, val grant: String, val connection: Connection)

internal class SignInDecision(val reply: AuthorizeReply, val outcome: Outcome, now: Long, val approved: Connection? = null) {
    enum class Outcome(val auditValue: String) { APPROVED("ok"), DECLINED("declined") }

    val expiresAtMs = now + AuthServer.CODE_TTL_MS
    var replacement: StagedReplacement? = null

    fun isExpired(now: Long) = expiresAtMs < now
}

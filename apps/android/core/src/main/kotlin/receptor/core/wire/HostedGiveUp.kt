package receptor.core.wire

data class HostedGiveUpReport(val atMs: Long, val request: String?, val result: Result) {
    enum class Result(val key: String) { DONE("done"), FAILED("failed") }

    fun isSeenBy(seenAtMs: Long?): Boolean = seenAtMs == atMs

    fun toStored(): String = listOfNotNull(atMs.toString(), result.key, request).joinToString(" ")

    companion object {
        const val AT = "hosted_give_up_at"
        const val REQUEST = "hosted_give_up_request"
        const val RESULT = "hosted_give_up_result"
        const val SEEN_AT = "hosted_give_up_seen_at"
        const val REQUEST_BYTES = 16
        private val REQUEST_RE = Regex("^[A-Za-z0-9_-]{22}$")

        fun parseRequest(value: String?): String? = value?.takeIf { REQUEST_RE.matches(it) }

        fun parseStored(value: String?): HostedGiveUpReport? {
            val parts = value?.split(' ') ?: return null
            if (parts.size !in 2..3) return null
            val report = parse(parts[0], parts.getOrNull(2), parts[1]) ?: return null
            return report.takeIf { parts.size == 2 || it.request != null }
        }

        fun parse(at: String?, request: String?, result: String?): HostedGiveUpReport? {
            val atMs = at?.toLongOrNull() ?: return null
            val parsed = Result.entries.firstOrNull { it.key == result } ?: return null
            return HostedGiveUpReport(atMs, parseRequest(request), parsed)
        }
    }
}

data class HostedGiveUpAsk(val request: String, val atMs: Long) {
    fun toStored(): String = "$request $atMs"

    companion object {
        fun parse(value: String?): HostedGiveUpAsk? {
            val parts = value?.split(' ') ?: return null
            if (parts.size != 2) return null
            val request = HostedGiveUpReport.parseRequest(parts[0]) ?: return null
            val atMs = parts[1].toLongOrNull() ?: return null
            return HostedGiveUpAsk(request, atMs)
        }
    }
}

sealed interface HostedGiveUpDecision {
    data object Unchanged : HostedGiveUpDecision
    data class OwnerGaveUp(val atMs: Long) : HostedGiveUpDecision
    data class OwnerGiveUpFailed(val atMs: Long) : HostedGiveUpDecision
    data class GivenUpWithoutOwner(val atMs: Long) : HostedGiveUpDecision
    data class Seen(val atMs: Long) : HostedGiveUpDecision

    companion object {
        const val NOT_ASKED_OUTCOME = "not asked by the owner"
        const val PENDING_LIMIT_MS = 10 * 60_000L

        fun isPending(ask: HostedGiveUpAsk?, nowMs: Long): Boolean = ask != null && nowMs - ask.atMs < PENDING_LIMIT_MS

        fun decide(report: HostedGiveUpReport?, ask: HostedGiveUpAsk?, seenAtMs: Long?): HostedGiveUpDecision {
            if (report == null || report.isSeenBy(seenAtMs)) return Unchanged
            val isOwners = ask != null && report.request == ask.request
            return when (report.result) {
                HostedGiveUpReport.Result.DONE -> if (isOwners) OwnerGaveUp(report.atMs) else GivenUpWithoutOwner(report.atMs)
                HostedGiveUpReport.Result.FAILED -> if (isOwners) OwnerGiveUpFailed(report.atMs) else Seen(report.atMs)
            }
        }
    }
}

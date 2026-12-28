package receptor.core.audit

import receptor.core.auth.TokenErrors

data class SignInRefusal(val client: String, val reason: String) {
    enum class Authorization(val wire: String) {
        PAIRING_CLOSED("pairing_closed"),
        APPROVAL_EXPIRED("approval_expired"),
        APPROVAL_MISMATCH("invalid_reply"),
        CLIENT_UNREADABLE("client_unreadable"),
        TOO_MANY_WAITING("over_limit"),
        PAUSED("paused"),
    }

    enum class Cause { REUSED, ENDED, UNFINISHED, OTHER_ADDRESS, UNEXPLAINED }

    val cause: Cause
        get() = when (reason) {
            TokenErrors.REFRESH_REUSED -> Cause.REUSED
            TokenErrors.REFRESH_INVALID, TokenErrors.REFRESH_INVALID_OR_EXPIRED, TokenErrors.CONNECTION_REVOKED -> Cause.ENDED
            TokenErrors.CODE_INVALID -> Cause.UNFINISHED
            TokenErrors.ISSUED_ELSEWHERE -> Cause.OTHER_ADDRESS
            else -> Cause.UNEXPLAINED
        }

    companion object {
        const val HEADER = "x-receptor-refusal"
        const val OUTCOME = "failed"
        private const val REFUSED = " refused: "
        private const val GRANT_SEPARATOR = ": "

        fun build(client: String, grant: String, reason: String): String = "$client$GRANT_SEPARATOR$grant$REFUSED$reason"

        fun find(detail: String): SignInRefusal? {
            if (REFUSED !in detail) return null
            val head = detail.substringBefore(REFUSED)
            if (GRANT_SEPARATOR !in head) return null
            return SignInRefusal(head.substringBeforeLast(GRANT_SEPARATOR), detail.substringAfter(REFUSED))
        }
    }
}

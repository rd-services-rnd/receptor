package receptor.core.auth

object TokenErrors {
    const val CODE_INVALID = "Code is invalid, used or expired"
    const val CONNECTION_REVOKED = "Connection was revoked"
    const val REFRESH_INVALID = "Refresh token is invalid"
    const val REFRESH_INVALID_OR_EXPIRED = "Refresh token is invalid or expired"
    const val REFRESH_REUSED = "Refresh token was reused; connection revoked"
    const val ISSUED_ELSEWHERE = "This was issued for another address"
}

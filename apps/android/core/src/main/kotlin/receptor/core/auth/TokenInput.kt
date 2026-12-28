package receptor.core.auth

class TokenInput private constructor(
    val clientId: String?,
    val secret: String?,
    val isResourceAllowed: Boolean,
    val grantName: String,
    val grant: TokenGrant,
) {
    companion object {
        private val GRANT_NAMES = setOf("authorization_code", "refresh_token")

        fun parse(form: Map<String, String>, basic: Pair<String, String>?, resource: String) = TokenInput(
            basic?.first ?: form["client_id"],
            basic?.second ?: form["client_secret"],
            form["resource"]?.let { AuthServer.sameResource(it, resource) } ?: true,
            form["grant_type"]?.takeIf { it in GRANT_NAMES } ?: "?",
            TokenGrant.parse(form),
        )
    }
}

sealed interface TokenGrant {
    class Refused(val reply: AuthReply) : TokenGrant
    class Code(val code: String, val redirectUri: String?, val verifier: CodeVerifier) : TokenGrant
    class Refresh(val token: String) : TokenGrant

    companion object {
        fun parse(form: Map<String, String>): TokenGrant = when (form["grant_type"]) {
            "authorization_code" -> form["code"]?.let { Code(it, form["redirect_uri"], CodeVerifier.parse(form["code_verifier"])) }
                ?: refused("invalid_request", "Missing code")
            "refresh_token" -> form["refresh_token"]?.let(::Refresh) ?: refused("invalid_request", "Missing refresh_token")
            else -> refused("unsupported_grant_type", "Use authorization_code or refresh_token")
        }

        private fun refused(code: String, description: String) = Refused(AuthServer.oauthError(400, code, description))
    }
}

sealed interface CodeVerifier {
    data object Missing : CodeVerifier
    class Challenge(val hash: String) : CodeVerifier

    companion object {
        fun parse(value: String?): CodeVerifier = value?.let { Challenge(receptor.core.sha256B64Url(it)) } ?: Missing
    }
}

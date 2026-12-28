package receptor.core.auth

import kotlinx.serialization.json.JsonObject

class AuthorizationInput private constructor(
    val client: ClientReference?,
    val redirectUri: OAuthUriInput?,
    val state: String?,
    val request: AuthorizationRequest,
) {
    companion object {
        fun parse(params: Map<String, String>, metadata: JsonObject?, resource: String, recordInputFailure: (String) -> Unit): AuthorizationInput = AuthorizationInput(
            params["client_id"]?.let { ClientReference.parse(it, metadata, recordInputFailure) },
            params["redirect_uri"]?.let { OAuthUriInput.parse(it, recordInputFailure) },
            params["state"],
            AuthorizationRequest.parse(params, resource),
        )
    }
}

sealed interface ClientReference {
    class Registered(val id: String) : ClientReference
    class Metadata(val id: String, val name: String, val redirectUris: List<String>) : ClientReference
    data object Unknown : ClientReference

    companion object {
        fun parse(clientId: String, metadata: JsonObject?, recordInputFailure: (String) -> Unit): ClientReference {
            when (val parsed = ClientIdInput.parse(clientId)) {
                is ClientIdInput.Registered -> return Registered(parsed.id)
                is ClientIdInput.MetadataUrl -> Unit
                ClientIdInput.Missing -> return Unknown
            }
            if (metadata?.text("client_id") != clientId) return Unknown
            val redirects = metadata.redirectUris()?.map { OAuthUriInput.parse(it, recordInputFailure) }?.filter { it.isRedirectAllowed }.orEmpty()
            if (redirects.isEmpty()) return Unknown
            val name = ClientName.parse(metadata.text("client_name")) ?: OAuthUriInput.parse(clientId, recordInputFailure).host ?: clientId
            return Metadata(clientId, name, redirects.map { it.value })
        }
    }
}

sealed interface AuthorizationRequest {
    class Refused(val code: String, val description: String) : AuthorizationRequest
    class Challenge(val value: String, val resource: String) : AuthorizationRequest

    companion object {
        fun parse(params: Map<String, String>, resource: String): AuthorizationRequest {
            if (params["response_type"] != "code") return Refused("unsupported_response_type", "Only response_type=code is supported")
            val challenge = params["code_challenge"] ?: return Refused("invalid_request", "PKCE code_challenge is required")
            if ((params["code_challenge_method"] ?: "plain") != "S256") {
                return Refused("invalid_request", "code_challenge_method must be S256")
            }
            val askedResource = params["resource"]
            if (askedResource != null && !AuthServer.sameResource(askedResource, resource)) {
                return Refused("invalid_target", "Unknown resource: $askedResource")
            }
            return Challenge(challenge, resource)
        }
    }
}

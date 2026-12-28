package receptor.core.auth

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

sealed interface RegistrationInput {
    class Refused(val reply: AuthReply) : RegistrationInput
    class Client(val redirectUris: List<String>, val authMethod: String, val name: String) : RegistrationInput

    companion object {
        fun parse(metadata: JsonObject, recordInputFailure: (String) -> Unit): RegistrationInput {
            val redirects = metadata.redirectUris().orEmpty().map { OAuthUriInput.parse(it, recordInputFailure) }
            if (redirects.isEmpty()) return refused("invalid_redirect_uri", "redirect_uris is required")
            redirects.firstOrNull { !it.isRedirectAllowed }?.let {
                return refused("invalid_redirect_uri", "Redirect URI not allowed: ${it.value}")
            }
            val grants = (metadata["grant_types"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            if (grants != null && "authorization_code" !in grants) {
                return refused("invalid_client_metadata", "Only the authorization_code grant is supported")
            }
            val method = metadata.text("token_endpoint_auth_method") ?: "none"
            if (method !in listOf("none", "client_secret_post", "client_secret_basic")) {
                return refused("invalid_client_metadata", "Unsupported token_endpoint_auth_method: $method")
            }
            val name = ClientName.parse(metadata.text("client_name"))
                ?: redirects.first().receiver ?: "Unnamed client"
            return Client(redirects.map { it.value }, method, name)
        }

        private fun refused(code: String, description: String) = Refused(AuthServer.oauthError(400, code, description))
    }
}

internal fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.redirectUris() = (get("redirect_uris") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

package receptor.core.auth

import kotlinx.serialization.json.JsonObject

val TEST_SOURCE = SignInSource.ofPeer("test")

suspend fun Authority.authorizeFromTestSource(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String) =
    authorize(params, clientMetadata, issuer, resource, TEST_SOURCE)

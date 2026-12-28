package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.sha256B64Url
import java.net.URI
import java.net.URLDecoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class OAuthInputOrderTest {
    private val issuer = "https://phone.example"
    private val resource = "$issuer/mcp"
    private val redirect = "https://client.example/callback"
    private fun query(url: String) = URI(url).rawQuery.split('&').associate {
        val pair = it.split('=', limit = 2)
        pair[0] to URLDecoder.decode(pair[1], Charsets.UTF_8)
    }

    @Test fun pendingCapacityFollowsEveryParameterRefusalAndIgnoresTheRequestedScope() = runTest {
        val memory = MemoryOAuthStore()
        memory.putClient(OAuthClient("client", "Client", listOf(redirect), null, 1000))
        val pending = mutableListOf<PendingAuthorization>()
        val auth = AuthServer(memory, Clock { 1000 }, { pending += it }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        val base = mapOf("client_id" to "client", "response_type" to "code", "code_challenge" to "challenge", "code_challenge_method" to "S256")
        val scopes = listOf("unknown", " phone:read  phone:read ", "phone:act phone:read unknown")
        val sources = listOf(SignInSource.ofPeer("a"), SignInSource.ofPeer("a"), SignInSource.ofPeer("b"))
        for ((scope, source) in scopes.zip(sources)) assertEquals("pending", auth.authorize(base + ("scope" to scope), null, issuer, resource, source).kind)
        val cases = listOf(
            (base - "response_type") to ("unsupported_response_type" to "Only response_type=code is supported"),
            (base - "code_challenge") to ("invalid_request" to "PKCE code_challenge is required"),
            (base - "code_challenge_method") to ("invalid_request" to "code_challenge_method must be S256"),
            (base + ("resource" to "wrong")) to ("invalid_target" to "Unknown resource: wrong"),
            base to ("temporarily_unavailable" to "Too many sign-ins waiting on the phone"),
        )
        for ((params, error) in cases) {
            val reply = auth.authorize(params + ("state" to "state"), null, issuer, resource, SignInSource.ofPeer("a"))
            assertEquals("redirect", reply.kind)
            assertEquals(mapOf("error" to error.first, "error_description" to error.second, "state" to "state", "iss" to issuer), query(reply.redirect!!))
        }
        assertEquals(scopes.size, pending.size)
    }

    @Test fun secretAndClientRefusalsKeepCodeAvailableForALaterValidRequest() = runTest {
        val memory = MemoryOAuthStore()
        val pending = mutableListOf<PendingAuthorization>()
        val auth = AuthServer(memory, Clock { 1000 }, { pending += it }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        val registration = auth.register(buildJsonObject {
            put("redirect_uris", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive(redirect))))
            put("token_endpoint_auth_method", "client_secret_basic")
        })
        val id = registration.body["client_id"]!!.jsonPrimitive.content
        val secret = registration.body["client_secret"]!!.jsonPrimitive.content
        val verifier = "verifier"
        val start = auth.authorizeFromTestSource(mapOf("client_id" to id, "response_type" to "code", "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256"), null, issuer, resource)
        auth.decide(start.pendingId!!, true)
        val code = query(auth.poll(start.pendingId).redirect!!)["code"]!!
        val fields = mapOf("client_id" to id, "grant_type" to "authorization_code", "code" to code, "code_verifier" to verifier)
        for (basic in listOf(id to "wrong", "unknown" to secret)) {
            val refusal = auth.token(fields, basic, resource)
            assertEquals(401, refusal.status)
            assertEquals(if (basic.first == id) "Bad client secret" else "Unknown client", refusal.body["error_description"]!!.jsonPrimitive.content)
        }
        val tokens = auth.token(fields, id to secret, resource)
        assertEquals(200, tokens.status)
        assertNotNull(auth.check(tokens.body["access_token"]!!.jsonPrimitive.content, resource))
    }

    @Test fun multipleRegisteredRedirectsStillRequireAnExplicitRedirectBeforeTheGate() = runTest {
        val memory = MemoryOAuthStore()
        memory.putClient(OAuthClient("client", "Client", listOf(redirect, "$redirect/second"), null, 1000))
        var gateCalls = 0
        val auth = AuthServer(memory, Clock { 1000 }, {}, { gateCalls++; "Paused" }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
        val missing = auth.authorizeFromTestSource(mapOf("client_id" to "client"), null, issuer, resource)
        assertEquals(AuthorizeReply("error", refusal = "client_unreadable", message = "This sign-in link is incomplete. Start again from your app."), missing)
        val unknown = auth.authorizeFromTestSource(mapOf("client_id" to "unknown"), null, issuer, resource)
        assertEquals(AuthorizeReply("error", refusal = "client_unreadable", message = "This app isn't set up to connect to this phone. Remove Receptor from your app and add it again."), unknown)
        assertEquals(0, gateCalls)
        val valid = auth.authorizeFromTestSource(mapOf("client_id" to "client", "redirect_uri" to redirect), null, issuer, resource)
        assertEquals("access_denied", query(valid.redirect!!)["error"])
        assertEquals(1, gateCalls)
    }
}

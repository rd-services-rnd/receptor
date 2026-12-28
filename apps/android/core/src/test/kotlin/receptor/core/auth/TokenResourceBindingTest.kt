package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.sha256B64Url
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TokenResourceBindingTest {
    private var now = 1_000_000L
    private val pendings = mutableListOf<PendingAuthorization>()
    private val store = MemoryOAuthStore()
    private val server = AuthServer(store, Clock { now }, { pendings += it }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
    private val direct = "http://phone.example"
    private val gateway = "https://mcp.example.test"
    private val verifier = "a".repeat(50)
    private lateinit var clientId: String

    private suspend fun approveCode(issuer: String): String {
        clientId = server.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://claude.ai/cb"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val start = server.authorizeFromTestSource(mapOf(
            "client_id" to clientId, "redirect_uri" to "https://claude.ai/cb", "response_type" to "code",
            "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256",
        ), null, issuer, "$issuer/mcp")
        server.decide(start.pendingId!!, true)
        return URI(server.poll(start.pendingId).redirect!!).rawQuery.split('&').first { it.startsWith("code=") }.removePrefix("code=")
    }

    private suspend fun exchange(code: String, at: String) = server.token(
        mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId, "code_verifier" to verifier), null, "$at/mcp",
    )

    private suspend fun refresh(token: String, at: String) = server.token(
        mapOf("grant_type" to "refresh_token", "refresh_token" to token, "client_id" to clientId), null, "$at/mcp",
    )

    private fun AuthReply.text(key: String) = body[key]!!.jsonPrimitive.content

    @Test fun `a code issued at one address is refused at another, and still works where it was issued`() = runTest {
        val code = approveCode(direct)
        val elsewhere = exchange(code, gateway)
        assertEquals(400, elsewhere.status)
        assertEquals("invalid_grant", elsewhere.text("error"))
        assertEquals(200, exchange(code, direct).status)
    }

    @Test fun `a refresh token issued at one address is refused at another without rotating or revoking`() = runTest {
        val tokens = exchange(approveCode(direct), direct)
        val elsewhere = refresh(tokens.text("refresh_token"), gateway)
        assertEquals(400, elsewhere.status)
        assertEquals("invalid_grant", elsewhere.text("error"))
        assertTrue(store.connections().isNotEmpty())
        assertEquals(200, refresh(tokens.text("refresh_token"), direct).status)
    }

    @Test fun `a replay of a lost refresh reply is refused at another address and still works where it was issued`() = runTest {
        val tokens = exchange(approveCode(direct), direct)
        assertEquals(200, refresh(tokens.text("refresh_token"), direct).status)
        assertEquals(400, refresh(tokens.text("refresh_token"), gateway).status)
        assertTrue(store.connections().isNotEmpty())
        assertNotNull(refresh(tokens.text("refresh_token"), direct).takeIf { it.status == 200 })
    }

    @Test fun `a stored code with no address is refused`() = runTest {
        val code = approveCode(direct)
        val stored = store.takeCode(receptor.core.sha256Hex(code))!!
        store.putCode(stored.copy(resource = null))
        assertEquals(400, exchange(code, direct).status)
    }
}

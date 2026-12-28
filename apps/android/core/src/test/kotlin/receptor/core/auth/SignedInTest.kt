package receptor.core.auth

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.sha256B64Url
import receptor.core.testIds
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignedInTest {
    private var now = 1_000_000L
    private val store = MemoryOAuthStore()
    private val server = AuthServer(store, Clock { now }, {}, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
    private val resource = "https://phone.example/mcp"
    private val verifier = "a".repeat(50)
    private lateinit var clientId: String

    private class Approved(val connection: Connection, val code: String)

    private suspend fun approve(): Approved {
        clientId = server.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://claude.ai/cb"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val start = server.authorizeFromTestSource(mapOf(
            "client_id" to clientId, "redirect_uri" to "https://claude.ai/cb", "response_type" to "code",
            "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256", "resource" to resource,
        ), null, "https://phone.example", resource)
        val connection = assertNotNull(server.decide(start.pendingId!!, true))
        val code = URI(server.poll(start.pendingId).redirect!!).rawQuery.split('&').first { it.startsWith("code=") }.removePrefix("code=")
        return Approved(connection, code)
    }

    private suspend fun exchange(code: String): AuthReply =
        server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId, "code_verifier" to verifier), null, resource)

    private suspend fun refresh(token: String): AuthReply =
        server.token(mapOf("grant_type" to "refresh_token", "refresh_token" to token, "client_id" to clientId), null, resource)

    @Test fun `an approved agent is signed in while its code waits to be exchanged`() = runTest {
        val approved = approve()
        now += AuthServer.CODE_TTL_MS
        assertTrue(server.isSignedIn(approved.connection.id))
    }

    @Test fun `an approved agent that never exchanged its code is signed out once the code expires`() = runTest {
        val approved = approve()
        now += AuthServer.CODE_TTL_MS + 1
        assertFalse(server.isSignedIn(approved.connection.id))
        assertEquals(listOf(approved.connection.id), server.connections().map { it.id })
    }

    @Test fun `an agent with tokens stays signed in after its access token expires`() = runTest {
        val approved = approve()
        assertEquals(200, exchange(approved.code).status)
        now += AuthServer.ACCESS_TTL_MS + 1
        assertTrue(server.isSignedIn(approved.connection.id))
    }

    @Test fun `an agent is signed out once its refresh token expires`() = runTest {
        val approved = approve()
        assertEquals(200, exchange(approved.code).status)
        now += AuthServer.REFRESH_TTL_MS + 1
        assertFalse(server.isSignedIn(approved.connection.id))
    }

    @Test fun `a rotated refresh token keeps the agent signed in through its successor`() = runTest {
        val approved = approve()
        val first = exchange(approved.code).body["refresh_token"]!!.jsonPrimitive.content
        now += AuthServer.REFRESH_TTL_MS / 2
        assertEquals(200, refresh(first).status)
        now += AuthServer.REFRESH_TTL_MS / 2 + 1
        assertTrue(server.isSignedIn(approved.connection.id))
    }

    @Test fun `an unknown connection is not signed in`() {
        assertFalse(server.isSignedIn("nobody"))
    }

    @Test fun `an agent whose code waits has no refresh expiry yet`() = runTest {
        val approved = approve()
        assertNull(server.findRefreshExpiresAt(approved.connection.id))
    }

    @Test fun `the refresh expiry is the unused refresh token's and moves with each rotation`() = runTest {
        val approved = approve()
        val first = exchange(approved.code).body["refresh_token"]!!.jsonPrimitive.content
        assertEquals(now + AuthServer.REFRESH_TTL_MS, server.findRefreshExpiresAt(approved.connection.id))
        now += AuthServer.ACCESS_TTL_MS
        assertEquals(200, refresh(first).status)
        assertEquals(now + AuthServer.REFRESH_TTL_MS, server.findRefreshExpiresAt(approved.connection.id))
    }

    @Test fun `an expired refresh token gives no expiry`() = runTest {
        val approved = approve()
        assertEquals(200, exchange(approved.code).status)
        now += AuthServer.REFRESH_TTL_MS + 1
        assertNull(server.findRefreshExpiresAt(approved.connection.id))
    }
}

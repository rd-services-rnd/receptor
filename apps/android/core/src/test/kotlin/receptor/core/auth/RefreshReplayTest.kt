package receptor.core.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.sha256B64Url
import receptor.core.sha256Hex
import receptor.core.testIds
import java.net.URI
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RefreshReplayTest {
    private var now = 1_000_000L
    private val store = MemoryOAuthStore()
    private val failures = mutableListOf<String>()
    private var server = buildServer()
    private val resource = "https://phone.example/mcp"
    private val verifier = "a".repeat(50)
    private lateinit var clientId: String

    private data class Tokens(val access: String, val refresh: String)

    private fun buildServer(oauthStore: OAuthStore = store) = AuthServer(oauthStore, Clock { now }, {}, recordInputFailure = { failures += it }, ids = testIds(), pairing = heldPairingWindow())

    private suspend fun signIn(): Tokens {
        clientId = server.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://claude.ai/cb"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val start = server.authorizeFromTestSource(mapOf(
            "client_id" to clientId, "redirect_uri" to "https://claude.ai/cb", "response_type" to "code",
            "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256", "resource" to resource,
        ), null, "https://phone.example", resource)
        server.decide(start.pendingId!!, true)
        val code = URI(server.poll(start.pendingId).redirect!!).rawQuery.split('&').first { it.startsWith("code=") }.removePrefix("code=")
        val reply = server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId, "code_verifier" to verifier), null, resource)
        return reply.toTokens()!!
    }

    private suspend fun refresh(token: String): AuthReply =
        server.token(mapOf("grant_type" to "refresh_token", "refresh_token" to token, "client_id" to clientId), null, resource)

    private fun AuthReply.toTokens(): Tokens? = if (status != 200) null else
        Tokens(body["access_token"]!!.jsonPrimitive.content, body["refresh_token"]!!.jsonPrimitive.content)

    private fun isConnected() = store.connections().isNotEmpty()

    @Test fun `invalid Base64 in a stored replay is recorded and revokes the connection`() = runTest {
        assertCorruptReplayRejected("!", "Invalid refresh replay encoding")
    }

    @Test fun `unauthenticated ciphertext in a stored replay is recorded and revokes the connection`() = runTest {
        assertCorruptReplayRejected("A".repeat(48), "Invalid refresh replay ciphertext")
    }

    @Test fun `truncated ciphertext in a stored replay is recorded and revokes the connection`() = runTest {
        assertCorruptReplayRejected("AA==", "Invalid refresh replay ciphertext")
    }

    private suspend fun assertCorruptReplayRejected(sealedReply: String, failure: String) {
        val first = signIn()
        assertEquals(200, refresh(first.refresh).status)
        val used = assertNotNull(store.token(sha256Hex(first.refresh)))
        store.putToken(used.copy(replay = assertNotNull(used.replay).copy(sealedReply = sealedReply)))
        val reply = refresh(first.refresh)
        assertEquals(400, reply.status)
        assertEquals("invalid_grant", reply.body["error"]!!.jsonPrimitive.content)
        assertFalse(isConnected())
        assertEquals(listOf(failure), failures)
    }

    @Test fun `a lost phone reply survives relay restart until the successor is used`() = runTest {
        val first = signIn()
        val lost = assertNotNull(refresh(first.refresh).toTokens())
        now += 5 * 60_000L
        server = buildServer()
        val retried = assertNotNull(refresh(first.refresh).toTokens())
        assertEquals(lost, retried)
        assertNotNull(server.check(retried.access, resource))
        assertNotNull(refresh(retried.refresh).toTokens())
        assertTrue(isConnected())
    }

    @Test fun `a refresh whose reply was lost is answered again with the same tokens`() = runTest {
        val first = signIn()
        val lost = assertNotNull(refresh(first.refresh).toTokens())
        now += 22 * 60_000L
        assertEquals(lost, refresh(first.refresh).toTokens())
        assertNotNull(refresh(lost.refresh).toTokens())
        assertTrue(isConnected())
    }

    @Test fun `two refreshes sent at once get the same reply`() = runTest {
        val first = signIn()
        val requestsEntered = CyclicBarrier(2)
        server = buildServer(object : OAuthStore by store {
            override fun deleteExpiredBefore(cutoff: Long) {
                requestsEntered.await(2, TimeUnit.SECONDS)
                store.deleteExpiredBefore(cutoff)
            }
        })
        val firstRefresh = async(Dispatchers.Default) { refresh(first.refresh) }
        val secondRefresh = async(Dispatchers.Default) { refresh(first.refresh) }
        val one = assertNotNull(firstRefresh.await().toTokens())
        val two = assertNotNull(secondRefresh.await().toTokens())
        assertEquals(one, two)
        assertNotNull(server.check(one.access, resource))
    }

    @Test fun `the replay survives a restart`() = runTest {
        val first = signIn()
        val lost = assertNotNull(refresh(first.refresh).toTokens())
        server = buildServer()
        assertEquals(lost, refresh(first.refresh).toTokens())
    }

    @Test fun `a replay says how long the access token has left`() = runTest {
        val first = signIn()
        refresh(first.refresh)
        now += 5 * 60_000L
        assertEquals(AuthServer.ACCESS_TTL_MS / 1000 - 5 * 60, refresh(first.refresh).body["expires_in"]!!.jsonPrimitive.long)
        now += AuthServer.ACCESS_TTL_MS
        assertEquals(0, refresh(first.refresh).body["expires_in"]!!.jsonPrimitive.long)
    }

    @Test fun `once the new access token is used, the old refresh token is a reuse and revokes the family`() = runTest {
        val first = signIn()
        val next = assertNotNull(refresh(first.refresh).toTokens())
        assertNotNull(server.check(next.access, resource))
        val reuse = refresh(first.refresh)
        assertEquals(400, reuse.status)
        assertEquals("Refresh token was reused; connection revoked", reuse.body["error_description"]!!.jsonPrimitive.content)
        assertFalse(isConnected())
        assertNull(server.check(next.access, resource))
        assertEquals(400, refresh(next.refresh).status)
    }

    @Test fun `a used refresh token that has expired is refused and leaves the agent connected`() = runTest {
        val first = signIn()
        now += 60_000L
        val second = assertNotNull(refresh(first.refresh).toTokens())
        now += AuthServer.REFRESH_TTL_MS - 30_000L
        assertEquals(400, refresh(first.refresh).status)
        assertTrue(isConnected())
        assertNotNull(refresh(second.refresh).toTokens())
    }

    @Test fun `once the new refresh token is used, the old one is a reuse and revokes the family`() = runTest {
        val first = signIn()
        val next = assertNotNull(refresh(first.refresh).toTokens())
        val after = assertNotNull(refresh(next.refresh).toTokens())
        assertEquals(400, refresh(first.refresh).status)
        assertFalse(isConnected())
        assertNull(server.check(after.access, resource))
    }

    @Test fun `a replay still needs the right client`() = runTest {
        val first = signIn()
        val owner = clientId
        val lost = assertNotNull(refresh(first.refresh).toTokens())
        clientId = server.register(buildJsonObject {
            put("client_name", "Other")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://other.example/cb"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val other = refresh(first.refresh)
        assertEquals(400, other.status)
        assertEquals("Refresh token is invalid", other.body["error_description"]!!.jsonPrimitive.content)
        clientId = owner
        assertEquals(lost, refresh(first.refresh).toTokens())
    }

    @Test fun `a revoked connection is not brought back by a replay`() = runTest {
        val first = signIn()
        refresh(first.refresh)
        server.revokeAll()
        assertEquals(400, refresh(first.refresh).status)
        assertNull(store.connections().firstOrNull())
    }

    @Test fun `the stored replay holds no usable token`() = runTest {
        val first = signIn()
        val next = assertNotNull(refresh(first.refresh).toTokens())
        val stored = ReceptorJson.encodeToString(TokenRecord.serializer(), assertNotNull(store.token(sha256Hex(first.refresh))))
        assertFalse(next.access in stored)
        assertFalse(next.refresh in stored)
        assertFalse(first.refresh in stored)
    }
}

package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.sha256B64Url
import receptor.core.sha256Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OAuthExchangeTest {
    private val now = 10_000L
    private val resource = "https://phone.example/mcp"
    private val redirect = "https://client.example/callback"
    private val verifier = "verifier"
    private fun store() = MemoryOAuthStore().apply {
        putClient(OAuthClient("client", "Client", listOf(redirect), null, now))
        putConnection(Connection("connection", "client", "Client", redirect, "grant", now, now))
    }
    private fun server(store: OAuthStore, gate: () -> String? = { null }) = AuthServer(store, Clock { now }, {}, gate, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow())
    @Test fun aGrantStillNamesItsConnectionForTheAuditWhilePaused() {
        val paused = server(store()) { "Paused" }
        assertNull(paused.connectionForGrant("grant"))
        assertEquals("connection", paused.findConnectionIdForGrantEvenWhenClosed("grant"))
        assertNull(paused.findConnectionIdForGrantEvenWhenClosed("forged"))
    }

    private fun fields() = mapOf("client_id" to "client", "grant_type" to "authorization_code", "code" to "code", "code_verifier" to verifier)
    private fun assertError(reply: AuthReply, status: Int, code: String, description: String) {
        assertEquals(status, reply.status)
        assertEquals(setOf("error", "error_description"), reply.body.keys)
        assertEquals(code, reply.body["error"]!!.jsonPrimitive.content)
        assertEquals(description, reply.body["error_description"]!!.jsonPrimitive.content)
    }

    @Test fun codeRecordsKeepFailureOrderAndSingleUse() = runTest {
        val record = AuthCode(sha256Hex("code"), "connection", "client", redirect, sha256B64Url(verifier), resource, now)
        val cases = listOf(
            record.copy(expiresAt = now - 1) to "Code is invalid, used or expired",
            record.copy(clientId = "other") to "Code is invalid, used or expired",
            record.copy(connectionId = "missing") to "Connection was revoked",
            record.copy(codeChallenge = "wrong") to "PKCE verification failed",
        )
        for ((code, description) in cases) {
            val memory = store()
            memory.putCode(code)
            val auth = server(memory)
            assertError(auth.token(fields(), null, resource), 400, "invalid_grant", description)
            assertError(auth.token(fields(), null, resource), 400, "invalid_grant", "Code is invalid, used or expired")
        }
        val memory = store()
        memory.putCode(record)
        val auth = server(memory)
        val tokens = auth.token(fields(), null, resource)
        assertEquals(200, tokens.status)
        assertEquals(setOf("access_token", "token_type", "expires_in", "refresh_token"), tokens.body.keys)
        assertEquals("Bearer", tokens.body["token_type"]!!.jsonPrimitive.content)
        assertEquals("900", tokens.body["expires_in"]!!.jsonPrimitive.content)
        val access = tokens.body["access_token"]!!.jsonPrimitive.content
        assertEquals("connection", assertNotNull(auth.check(access, resource)).connectionId)
        assertError(auth.token(fields(), null, resource), 400, "invalid_grant", "Code is invalid, used or expired")
    }

    @Test fun refreshRecordsKeepFailureOrderRotationAndRevocation() = runTest {
        val fields = mapOf("client_id" to "client", "grant_type" to "refresh_token", "refresh_token" to "refresh")
        val record = TokenRecord(sha256Hex("refresh"), TokenRecord.Kind.REFRESH, "connection", resource, now)
        val cases = listOf(
            record.copy(expiresAt = now - 1) to "Refresh token is invalid or expired",
            record.copy(connectionId = "missing") to "Connection was revoked",
            record.copy(kind = TokenRecord.Kind.ACCESS) to "Refresh token is invalid or expired",
            record.copy(kind = TokenRecord.Kind.USED_REFRESH) to "Refresh token was reused; connection revoked",
        )
        for ((token, description) in cases) {
            val memory = store()
            memory.putToken(token)
            assertError(server(memory).token(fields, null, resource), 400, "invalid_grant", description)
            assertEquals(token.kind != TokenRecord.Kind.USED_REFRESH, memory.connection("connection") != null)
        }
        val memory = store()
        memory.putToken(record)
        memory.putConnection(memory.connection("connection")!!.copy(clientId = "other"))
        assertError(server(memory).token(fields, null, resource), 400, "invalid_grant", "Refresh token is invalid")
        assertNotNull(memory.connection("connection"))
        memory.putConnection(memory.connection("connection")!!.copy(clientId = "client"))
        val auth = server(memory)
        val tokens = auth.token(fields, null, resource)
        assertEquals(200, tokens.status)
        assertEquals(TokenRecord.Kind.USED_REFRESH, memory.token(sha256Hex("refresh"))!!.kind)
        val rotated = tokens.body["refresh_token"]!!.jsonPrimitive.content
        assertEquals(200, auth.token(fields + ("refresh_token" to rotated), null, resource).status)
        assertError(auth.token(fields, null, resource), 400, "invalid_grant", "Refresh token was reused; connection revoked")
        assertNull(auth.check(tokens.body["access_token"]!!.jsonPrimitive.content, resource))
    }

    @Test fun tokenGateClientAndResourceChecksKeepStoreSideEffectOrder() = runTest {
        val memory = store()
        val events = mutableListOf<String>()
        val traced = object : OAuthStore by memory {
            override fun client(clientId: String): OAuthClient? {
                events += "client:$clientId"
                return memory.client(clientId)
            }
            override fun deleteExpiredBefore(cutoff: Long) {
                events += "deleteExpiredBefore"
                memory.deleteExpiredBefore(cutoff)
            }
            override fun takeCode(codeHash: String): AuthCode? {
                events += "takeCode"
                return memory.takeCode(codeHash)
            }
        }
        var reason: String? = "Paused"
        val auth = server(traced) { events += "gate"; reason }
        assertError(auth.token(fields(), null, resource), 503, "temporarily_unavailable", "Paused")
        assertEquals(listOf("gate", "client:client"), events)
        reason = null
        events.clear()
        assertError(auth.token(fields() + ("resource" to "wrong"), null, resource), 400, "invalid_target", "Unknown resource")
        assertEquals(listOf("gate", "client:client", "client:client"), events)
        events.clear()
        assertError(auth.token(fields() - "code", null, resource), 400, "invalid_request", "Missing code")
        assertEquals(listOf("gate", "client:client", "deleteExpiredBefore", "client:client"), events)
        events.clear()
        assertError(auth.token(fields(), null, resource), 400, "invalid_grant", "Code is invalid, used or expired")
        assertEquals(listOf("gate", "client:client", "deleteExpiredBefore", "takeCode", "client:client"), events)
    }
}

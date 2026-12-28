package receptor.core.auth

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.audit.AuditAction
import receptor.core.audit.SignInRefusal
import receptor.core.audit.TokenRefusal
import receptor.core.sha256B64Url
import receptor.core.sha256Hex
import receptor.core.testIds
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TokenRefusalAuditTest {
    private class Recorded(val action: AuditAction, val detail: String, val outcome: String)

    private var now = 1_000_000L
    private var paused: String? = null
    private val recorded = mutableListOf<Recorded>()
    private val store = MemoryOAuthStore()
    private val server = AuthServer(
        store, Clock { now }, {}, gate = { paused },
        log = { action, detail, outcome -> recorded += Recorded(action, detail, outcome) },
        ids = testIds(), recordInputFailure = {}, pairing = heldPairingWindow(),
    )
    private val resource = "https://phone.example/mcp"
    private val verifier = "a".repeat(50)

    private fun refusals() = recorded.filter { it.action == AuditAction.TOKEN_REFUSED }.map { TokenRefusal.find(it.detail, it.outcome) }

    private suspend fun signIn(name: String): String {
        val clientId = server.register(buildJsonObject {
            put("client_name", name)
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://claude.ai/cb"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val start = server.authorizeFromTestSource(mapOf(
            "client_id" to clientId, "redirect_uri" to "https://claude.ai/cb", "response_type" to "code",
            "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256", "resource" to resource,
        ), null, "https://phone.example", resource)
        server.decide(start.pendingId!!, true)
        val code = URI(server.poll(start.pendingId).redirect!!).rawQuery.split('&').first { it.startsWith("code=") }.removePrefix("code=")
        val reply = server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId, "code_verifier" to verifier), null, resource)
        return reply.body["access_token"]!!.jsonPrimitive.content
    }

    @Test fun `a call with a token the phone doesn't know is recorded`() = runTest {
        assertNull(server.check("made-up", resource))
        assertEquals(listOf<TokenRefusal?>(TokenRefusal.UnknownToken), refusals())
    }

    @Test fun `a token used at another address is recorded with the agent's name`() = runTest {
        val access = signIn("Claude")
        assertNull(server.check(access, "https://other.example/mcp"))
        assertEquals(listOf<TokenRefusal?>(TokenRefusal.OtherAddress("Claude")), refusals())
    }

    @Test fun `an accepted token and an expired one are not recorded`() = runTest {
        val access = signIn("Claude")
        assertNotNull(server.check(access, resource))
        now += AuthServer.ACCESS_TTL_MS + 1
        assertNull(server.check(access, resource))
        assertEquals(emptyList(), refusals())
    }

    @Test fun `an expired token isn't an unknown agent after another agent signs in`() = runTest {
        val access = signIn("Claude")
        now += AuthServer.ACCESS_TTL_MS + 1
        signIn("ChatGPT")
        assertNull(server.check(access, resource))
        assertEquals(emptyList(), refusals())
    }

    @Test fun `nothing is recorded while the phone is paused`() = runTest {
        paused = "Paused"
        assertNull(server.check("made-up", resource))
        assertEquals(emptyList(), refusals())
    }

    @Test fun `failed exchanges have their own minute limit and never hide a successful sign-in`() = runTest {
        fun failures() = recorded.count { it.action == AuditAction.SIGNIN_TOKEN && it.outcome == SignInRefusal.OUTCOME }
        val limit = AuthServer.TOKEN_REFUSALS_RECORDED_PER_MINUTE
        repeat(limit + 1) {
            assertEquals(401, server.token(emptyMap(), null, resource).status)
        }
        assertEquals(limit, failures())
        server.check("unknown", resource)
        assertEquals(listOf<TokenRefusal?>(TokenRefusal.UnknownToken), refusals())
        signIn("Client")
        assertEquals(listOf("Client: sign-in finished"), recorded.filter { it.action == AuditAction.SIGNIN_TOKEN && it.outcome == "ok" }.map { it.detail })
        now += 60_000
        server.token(emptyMap(), null, resource)
        assertEquals(limit + 1, failures())
    }

    @Test fun `a reused refresh token is recorded even when the minute limit is used up`() = runTest {
        signIn("Claude")
        val connection = store.connections().single()
        repeat(AuthServer.TOKEN_REFUSALS_RECORDED_PER_MINUTE + 1) { server.token(emptyMap(), null, resource) }
        store.putToken(TokenRecord(sha256Hex("used"), TokenRecord.Kind.USED_REFRESH, connection.id, resource, now + 1))
        server.token(mapOf("grant_type" to "refresh_token", "refresh_token" to "used", "client_id" to connection.clientId), null, resource)
        assertEquals(SignInRefusal("Claude", TokenErrors.REFRESH_REUSED), SignInRefusal.find(recorded.last().detail))
        assertEquals(emptyList(), store.connections())
    }

    @Test fun `a flood of refused tokens records only a few each minute`() = runTest {
        repeat(100) { server.check("made-up-$it", resource) }
        assertEquals(AuthServer.TOKEN_REFUSALS_RECORDED_PER_MINUTE, refusals().size)
        now += 60_000
        server.check("made-up-later", resource)
        assertEquals(AuthServer.TOKEN_REFUSALS_RECORDED_PER_MINUTE + 1, refusals().size)
    }

    @Test fun `a refusal reads back from its stored form only`() {
        assertEquals(TokenRefusal.OtherAddress("Claude: work"), TokenRefusal.find("Claude: work", TokenRefusal.OtherAddress("Claude: work").outcome))
        assertEquals(TokenRefusal.UnknownToken, TokenRefusal.find("", TokenRefusal.UnknownToken.outcome))
        assertNull(TokenRefusal.find("Claude", "denied"))
    }
}

package receptor.server.hosted

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.audit.SignInRefusal
import receptor.core.auth.AuthServer
import receptor.core.auth.Authority
import receptor.core.auth.AuthorizeReply
import receptor.core.auth.SignInSource
import receptor.core.expected.ExpectedText
import receptor.core.sha256B64Url
import receptor.server.http.HttpConfig
import receptor.server.http.testHosts

class GatewayApprovalTest : GatewayLinkFixture() {
    private val location = "https://claude.ai/callback?code=c1&state=s1&iss=https%3A%2F%2Fmcp.example.test"
    private val waiting = AuthorizeReply("pending", pendingId = "pending_1", clientName = "Claude", matchNumber = "42")
    private val answered = AuthorizeReply("redirect", redirect = location)
    private val refused = AuthServer.pageError(AuthServer.PAIRING_CLOSED).copy(refusal = "pairing_closed")
    private val inJson = mapOf("accept" to "application/json")

    private inner class ScriptedAuthority(private val reply: AuthorizeReply) : Authority by auth {
        override suspend fun authorize(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String, source: SignInSource) = reply
        override suspend fun poll(pendingId: String, issuer: String?) = reply
    }

    private fun answering(reply: AuthorizeReply, block: suspend (ask: suspend (path: String, headers: Map<String, String>) -> Reply) -> Unit) {
        var asked = 0
        gateway(HttpConfig(mcp, ScriptedAuthority(reply), recordInputFailure = {}, allowedHosts = { testHosts() })) {
            block { path, headers ->
                asked += 1
                toPhone.send(frame(id(asked), "GET", path, headers))
                awaitReply(id(asked))
            }
        }
    }

    private fun assertJson(reply: AuthorizeReply, status: Int, body: String, refusal: String?) = answering(reply) { ask ->
        for (path in listOf("/authorize?client_id=rc_1", "/authorize/wait?id=pending_1")) {
            val got = ask(path, inJson)
            assertEquals(status, got.status, path)
            assertEquals(body, got.body, path)
            assertEquals("application/json", got.headers.text("content-type"), path)
            assertEquals("no-store", got.headers.text("cache-control"), path)
            assertEquals(refusal, got.headers.text(SignInRefusal.HEADER), path)
            assertNull(got.headers.text("location"), path)
        }
    }

    private fun assertUnchangedWithoutJson(reply: AuthorizeReply, status: Int, page: String?, headers: Map<String, String>) = answering(reply) { ask ->
        for (accept in listOf(emptyMap(), mapOf("accept" to "text/html,*/*;q=0.8"), mapOf("accept" to "application/json-seq"))) {
            val got = ask("/authorize/wait?id=pending_1", accept)
            assertEquals(status, got.status)
            assertEquals(headers, got.headers.mapValues { it.value.jsonPrimitive.content })
            if (page == null) assertEquals("", got.body) else ExpectedText.requireMatch(this, page, got.body)
        }
    }

    private val pageHeaders = mapOf(
        "content-security-policy" to "default-src 'none'; style-src 'unsafe-inline'",
        "x-frame-options" to "DENY",
        "referrer-policy" to "no-referrer",
        "content-type" to "text/html; charset=UTF-8",
    )

    @Test fun `a waiting request names its id and its number to match`() =
        assertJson(waiting, 200, """{"status":"waiting","id":"pending_1","matchNumber":"42"}""", refusal = null)

    @Test fun `a waiting request leaves out a number that can't be shown`() =
        assertJson(waiting.copy(matchNumber = "<b>"), 200, """{"status":"waiting","id":"pending_1"}""", refusal = null)

    @Test fun `an answered request carries the callback address and sends no redirect`() =
        assertJson(answered, 200, """{"status":"answered","location":"$location"}""", refusal = null)

    @Test fun `a refused request names the reason in the body and the header`() =
        assertJson(refused, 400, """{"status":"refused","reason":"pairing_closed"}""", refusal = "pairing_closed")

    @Test fun `a refused request with no named reason leaves the reason out`() =
        assertJson(AuthServer.pageError("Gone"), 400, """{"status":"refused"}""", refusal = null)

    @Test fun `a wait with no id is refused in JSON`() = answering(waiting) { ask ->
        val got = ask("/authorize/wait", inJson)
        assertEquals(400, got.status)
        assertEquals("""{"status":"refused"}""", got.body)
    }

    @Test fun `a paused phone refuses in JSON with its reason`() = answering(AuthServer.pageError(AuthServer.APP_NOT_SET_UP).copy(refusal = "paused")) { ask ->
        assertEquals("""{"status":"refused","reason":"paused"}""", ask("/authorize?client_id=rc_1", inJson).body)
    }

    @Test fun `without the header a waiting request is the page it always was`() =
        assertUnchangedWithoutJson(waiting, 200, "waiting-page.txt", pageHeaders)

    @Test fun `without the header an answered request is the redirect it always was`() =
        assertUnchangedWithoutJson(answered, 302, page = null, mapOf("location" to location))

    @Test fun `without the header a refused request is the page it always was`() =
        assertUnchangedWithoutJson(refused, 400, "refused-page.txt", pageHeaders + (SignInRefusal.HEADER to "pairing_closed"))

    @Test fun `an agent signs in with the phone answering in JSON throughout`() = gateway {
        val clientId = auth.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("http://localhost:5555/callback"))))
        }).body.getValue("client_id").jsonPrimitive.content
        val state = "b".repeat(32)
        val query = "response_type=code&client_id=$clientId&code_challenge=${sha256B64Url("v".repeat(64))}&code_challenge_method=S256&state=$state"
        toPhone.send(frame(id(1), "GET", "/authorize?$query", inJson + ("x-receptor-approval" to """{"id":"$state","name":"Pixel","ttlMs":180000}""")))
        val asked = awaitReply(id(1)).toJson()
        val pending = pendings.single()
        assertEquals(pending.id, asked.text("id"))
        assertEquals(pending.match.answer, asked.text("matchNumber"))
        auth.decide(pending.id, true)
        toPhone.send(frame(id(2), "GET", "/authorize/wait?id=${pending.id}", inJson))
        val done = awaitReply(id(2)).toJson()
        assertEquals("answered", done.text("status"))
        val code = Regex("code=([^&]+)").find(done.text("location")!!)!!.groupValues[1]
        toPhone.send(frame(id(3), "POST", "/token", mapOf("content-type" to "application/x-www-form-urlencoded"),
            "grant_type=authorization_code&code=$code&client_id=$clientId&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcallback&code_verifier=${"v".repeat(64)}"))
        assertTrue("access_token" in awaitReply(id(3)).toJson())
    }

    private fun Reply.toJson(): JsonObject = ReceptorJson.parseToJsonElement(body).jsonObject
}

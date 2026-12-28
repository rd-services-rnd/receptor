package receptor.core.auth

import receptor.core.testIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.sha256B64Url
import receptor.core.wire.ExecMode
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthServerTest {
    private var now = 1_000_000L
    private val pendings = mutableListOf<PendingAuthorization>()
    private var gateReason: String? = null
    private val store = MemoryOAuthStore()
    private val execModes = mutableMapOf<String, ExecMode>()
    private val server = AuthServer(
        store, Clock { now }, { pendings += it }, { gateReason }, recordInputFailure = {}, ids = testIds(), pairing = heldPairingWindow(),
        findExecMode = { execModes[it] ?: ExecMode.RECEPTOR }, pollWaitMs = 0L,
    )
    private val issuer = "https://phone.example"
    private val resource = "https://phone.example/mcp"
    private val verifier = "a".repeat(50)

    private suspend fun register(redirect: String = "https://claude.ai/api/mcp/auth_callback"): String {
        val reply = server.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(redirect))))
        })
        assertEquals(201, reply.status)
        return reply.body["client_id"]!!.jsonPrimitive.content
    }

    private suspend fun authorize(clientId: String, redirect: String = "https://claude.ai/api/mcp/auth_callback") =
        server.authorizeFromTestSource(mapOf(
            "client_id" to clientId, "redirect_uri" to redirect, "response_type" to "code",
            "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256",
            "state" to "xyz", "resource" to resource,
        ), null, issuer, resource)

    private fun query(url: String) = URI(url).rawQuery.split('&').associate {
        val (k, v) = it.split('=', limit = 2); k to java.net.URLDecoder.decode(v, Charsets.UTF_8)
    }

    @Test fun fullFlow() = runTest {
        val clientId = register()
        val start = authorize(clientId)
        assertEquals("pending", start.kind)
        assertEquals("Claude", pendings.single().clientName)
        assertEquals("pending", server.poll(start.pendingId!!).kind)

        val connection = assertNotNull(server.decide(start.pendingId, true))
        val done = server.poll(start.pendingId)
        assertEquals("redirect", done.kind)
        val q = query(done.redirect!!)
        assertEquals("xyz", q["state"]); assertEquals(issuer, q["iss"])

        val tokens = server.token(mapOf("grant_type" to "authorization_code", "code" to q["code"]!!, "client_id" to clientId,
            "redirect_uri" to "https://claude.ai/api/mcp/auth_callback", "code_verifier" to verifier, "resource" to resource), null, resource)
        assertEquals(200, tokens.status, tokens.body.toString())
        val access = tokens.body["access_token"]!!.jsonPrimitive.content
        val principal = assertNotNull(server.check(access, resource))
        assertEquals(connection.grant, principal.grant)
        assertNull(server.check(access, "https://other.example/mcp"), "audience bound")

        val again = server.token(mapOf("grant_type" to "authorization_code", "code" to q["code"]!!, "client_id" to clientId, "code_verifier" to verifier), null, resource)
        assertEquals(400, again.status)

        val refresh = tokens.body["refresh_token"]!!.jsonPrimitive.content
        val rotated = server.token(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId), null, resource)
        assertEquals(200, rotated.status)
        assertNotNull(server.check(rotated.body["access_token"]!!.jsonPrimitive.content, resource))
        val reuse = server.token(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId), null, resource)
        assertEquals(400, reuse.status)
        assertNull(server.check(rotated.body["access_token"]!!.jsonPrimitive.content, resource))
    }

    @Test fun `owner choices are saved before the browser gets the code`() = runTest {
        val clientId = register()
        val pendingId = assertNotNull(authorize(clientId).pendingId)
        var configuredId: String? = null

        val connection = assertNotNull(server.decide(pendingId, true) {
            assertEquals(it, store.connection(it.id))
            assertEquals("pending", kotlinx.coroutines.runBlocking { server.poll(pendingId) }.kind)
            configuredId = it.id
        })

        assertEquals(connection.id, configuredId)
        assertNotNull(query(assertNotNull(server.poll(pendingId).redirect))["code"])
    }

    @Test fun expiry() = runTest {
        val clientId = register()
        val start = authorize(clientId)
        server.decide(start.pendingId!!, true)
        val code = query(server.poll(start.pendingId).redirect!!)["code"]!!
        val tokens = server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId, "code_verifier" to verifier), null, resource)
        val access = tokens.body["access_token"]!!.jsonPrimitive.content
        now += AuthServer.ACCESS_TTL_MS + 1
        assertNull(server.check(access, resource))
    }

    @Test fun pkceFailure() = runTest {
        val clientId = register()
        val start = authorize(clientId)
        server.decide(start.pendingId!!, true)
        val code = query(server.poll(start.pendingId).redirect!!)["code"]!!
        val bad = server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId, "code_verifier" to "b".repeat(50)), null, resource)
        assertEquals(400, bad.status)
        assertEquals("invalid_grant", bad.body["error"]!!.jsonPrimitive.content)
    }

    @Test fun declineAndTimeout() = runTest {
        val clientId = register()
        val a = authorize(clientId)
        server.decide(a.pendingId!!, false)
        assertEquals("access_denied", query(server.poll(a.pendingId).redirect!!)["error"])
        val b = authorize(clientId)
        now += AuthServer.APPROVAL_TIMEOUT_MS + 1
        assertEquals("access_denied", query(server.poll(b.pendingId!!).redirect!!)["error"])
    }

    @Test fun `direct approval after the deadline fails without a poll`() = runTest {
        val id = assertNotNull(authorize(register()).pendingId)
        now += AuthServer.APPROVAL_TIMEOUT_MS + 1
        assertNull(server.decide(id, true))
        assertEquals("access_denied", query(server.poll(id).redirect!!)["error"])
        assertTrue(store.connections().isEmpty())
    }

    @Test fun `direct approval and polling expire at the advertised deadline`() = runTest {
        val client = register()
        val approval = assertNotNull(authorize(client).pendingId)
        val poll = assertNotNull(authorize(client).pendingId)
        now += AuthServer.APPROVAL_TIMEOUT_MS
        assertNull(server.decide(approval, true))
        assertEquals("access_denied", query(server.poll(poll).redirect!!)["error"])
        assertEquals(now, pendings.first().approvalDeadlineMs)
    }

    @Test fun redirectRules() = runTest {
        assertTrue(OAuthUriInput.parse("http://localhost:3000/cb", recordInputFailure = {}).isRedirectAllowed)
        assertTrue(!OAuthUriInput.parse("http://evil.example/cb", recordInputFailure = {}).isRedirectAllowed)
        assertTrue(!OAuthUriInput.parse("javascript:alert(1)", recordInputFailure = {}).isRedirectAllowed)
        assertTrue(AuthServer.redirectMatches("http://localhost:3000/cb", OAuthUriInput.parse("http://localhost:4567/cb", recordInputFailure = {}), recordInputFailure = {}))
        assertTrue(!AuthServer.redirectMatches("https://a.example/cb", OAuthUriInput.parse("https://a.example/cb2", recordInputFailure = {}), recordInputFailure = {}))
        val clientId = register()
        val wrong = server.authorizeFromTestSource(mapOf("client_id" to clientId, "redirect_uri" to "https://evil.example/cb", "response_type" to "code",
            "code_challenge" to "x", "code_challenge_method" to "S256"), null, issuer, resource)
        assertEquals("error", wrong.kind, "never redirect to an unregistered URI")
    }

    @Test fun pkceRequiredAndS256Only() = runTest {
        val clientId = register()
        val noPkce = server.authorizeFromTestSource(mapOf("client_id" to clientId, "response_type" to "code"), null, issuer, resource)
        assertEquals("invalid_request", query(noPkce.redirect!!)["error"])
        val plain = server.authorizeFromTestSource(mapOf("client_id" to clientId, "response_type" to "code", "code_challenge" to "x", "code_challenge_method" to "plain"), null, issuer, resource)
        assertEquals("invalid_request", query(plain.redirect!!)["error"])
    }

    @Test fun killSwitchClosesEverything() = runTest {
        val clientId = register()
        val start = authorize(clientId)
        server.decide(start.pendingId!!, true)
        val code = query(server.poll(start.pendingId).redirect!!)["code"]!!
        val access = server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId, "code_verifier" to verifier), null, resource)
            .body["access_token"]!!.jsonPrimitive.content
        gateReason = "Paused"
        assertNull(server.check(access, resource))
        assertEquals(false, server.available())
        val refused = server.token(mapOf("grant_type" to "refresh_token", "refresh_token" to "x", "client_id" to clientId), null, resource)
        assertEquals(503, refused.status)
        assertEquals("temporarily_unavailable", refused.body["error"]!!.jsonPrimitive.content)
        gateReason = null
        assertEquals(access.isNotEmpty(), server.check(access, resource) != null)
        server.revokeAll()
        assertNull(server.check(access, resource))
        assertTrue(store.connections().isEmpty())
    }

    private suspend fun signIn(clientId: String): Pair<Connection, String> {
        val start = authorize(clientId)
        val connection = assertNotNull(server.decide(start.pendingId!!, true))
        val code = query(server.poll(start.pendingId).redirect!!)["code"]!!
        val tokens = server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId,
            "redirect_uri" to "https://claude.ai/api/mcp/auth_callback", "code_verifier" to verifier, "resource" to resource), null, resource)
        assertEquals(200, tokens.status, tokens.body.toString())
        return connection to tokens.body["access_token"]!!.jsonPrimitive.content
    }

    @Test fun aReSignInKeepsTheConnectionAndChangesTheGrant() = runTest {
        val clientId = register()
        val (first, firstToken) = signIn(clientId)
        val (second, secondToken) = signIn(clientId)
        assertEquals(first.id, second.id)
        assertTrue(first.grant != second.grant)
        assertEquals(listOf(second.id), store.connections().map { it.id })
        assertNull(server.check(firstToken, resource))
        assertEquals(second.id, server.check(secondToken, resource)?.connectionId)
    }

    @Test fun aPrincipalCarriesTheExecModeFoundForItsOwnConnection() = runTest {
        val (connection, token) = signIn(register())
        assertEquals(ExecMode.RECEPTOR, server.check(token, resource)?.execMode)
        execModes[connection.id] = ExecMode.SHELL
        assertEquals(ExecMode.SHELL, server.check(token, resource)?.execMode)
    }

    @Test fun confidentialClientNeedsSecret() = runTest {
        val reply = server.register(buildJsonObject {
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://x.example/cb"))))
            put("token_endpoint_auth_method", "client_secret_post")
        })
        val id = reply.body["client_id"]!!.jsonPrimitive.content
        val secret = reply.body["client_secret"]!!.jsonPrimitive.content
        val start = server.authorizeFromTestSource(mapOf("client_id" to id, "response_type" to "code", "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256"), null, issuer, resource)
        server.decide(start.pendingId!!, true)
        val code = query(server.poll(start.pendingId).redirect!!)["code"]!!
        val noSecret = server.token(mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to id, "code_verifier" to verifier), null, resource)
        assertEquals(401, noSecret.status)
        val start2 = server.authorizeFromTestSource(mapOf("client_id" to id, "response_type" to "code", "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256"), null, issuer, resource)
        server.decide(start2.pendingId!!, true)
        val code2 = query(server.poll(start2.pendingId).redirect!!)["code"]!!
        val ok = server.token(mapOf("grant_type" to "authorization_code", "code" to code2, "code_verifier" to verifier), id to secret, resource)
        assertEquals(200, ok.status)
    }

    @Test fun metadataDocumentClient() = runTest {
        val cid = "https://claude.ai/oauth/mcp-client.json"
        val doc = buildJsonObject {
            put("client_id", cid); put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive("https://claude.ai/api/mcp/auth_callback"))))
        }
        val start = server.authorizeFromTestSource(mapOf("client_id" to cid, "response_type" to "code", "code_challenge" to "c", "code_challenge_method" to "S256"), doc, issuer, resource)
        assertEquals("pending", start.kind)
        val forged = server.authorizeFromTestSource(mapOf("client_id" to cid, "response_type" to "code", "code_challenge" to "c", "code_challenge_method" to "S256"),
            buildJsonObject { put("client_id", "https://evil.example/x.json") }, issuer, resource)
        assertEquals("error", forged.kind)
    }

    @Test fun pollWaitsForConcurrentDecisionAndWakesImmediately() = runBlocking<Unit> {
        val audit = mutableListOf<String>()
        val target = buildLongPollServer(audit = audit)
        val pendingId = startSignInOn(target)

        val waiting = async(Dispatchers.Default) { target.poll(pendingId) }
        delay(40)
        assertNotNull(target.decide(pendingId, true))
        val reply = waiting.await()
        assertEquals("redirect", reply.kind)
        assertNotNull(query(assertNotNull(reply.redirect))["code"])
        assertEquals(listOf("signin.handed_back:ok:Claude: the sign-in page picked up the answer"), audit)
    }

    private fun buildLongPollServer(
        clockNow: () -> Long = { now },
        audit: MutableList<String> = mutableListOf(),
        pollWaitMs: Long = AuthServer.DEFAULT_POLL_WAIT_MS,
    ) = AuthServer(
        store,
        Clock(clockNow),
        { pendings += it },
        { gateReason },
        log = { action, detail, outcome -> audit += "${action.key}:$outcome:$detail" },
        ids = testIds(),
        recordInputFailure = {},
        pairing = heldPairingWindow(),
        pollWaitMs = pollWaitMs,
    )

    private suspend fun startSignInOn(target: AuthServer, redirect: String = "https://claude.ai/api/mcp/auth_callback"): String {
        val reg = target.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", JsonArray(listOf(JsonPrimitive(redirect))))
        })
        val clientId = reg.body["client_id"]!!.jsonPrimitive.content
        val start = target.authorizeFromTestSource(mapOf(
            "client_id" to clientId, "redirect_uri" to redirect, "response_type" to "code",
            "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256",
            "state" to "xyz", "resource" to resource,
        ), null, issuer, resource)
        return assertNotNull(start.pendingId)
    }

    @Test fun `an approved redirect with an existing error parameter is recorded as approved`() = runTest {
        val audit = mutableListOf<String>()
        val target = buildLongPollServer(audit = audit)
        val id = startSignInOn(target, "https://claude.ai/cb?error=1")
        assertNotNull(target.decide(id, true))
        val params = query(target.poll(id).redirect!!)
        assertEquals("1", params["error"])
        assertNotNull(params["code"])
        assertEquals(listOf("signin.handed_back:ok:Claude: the sign-in page picked up the answer"), audit)
    }

    @Test fun pollWakesImmediatelyOnDeclineAndRevokeAll() = runBlocking<Unit> {
        val audit = mutableListOf<String>()
        val target = buildLongPollServer(audit = audit)
        val declinedId = startSignInOn(target)
        val waitingDecline = async(Dispatchers.Default) { target.poll(declinedId) }
        delay(30)
        target.decide(declinedId, false)
        val declined = waitingDecline.await()
        assertEquals("redirect", declined.kind)
        assertEquals("access_denied", query(assertNotNull(declined.redirect))["error"])
        assertEquals(listOf("signin.handed_back:declined:Claude: the sign-in page picked up the answer"), audit)

        val revokedId = startSignInOn(target)
        val waitingRevoke = async(Dispatchers.Default) { target.poll(revokedId) }
        delay(30)
        target.revokeAll()
        val revoked = waitingRevoke.await()
        assertEquals("redirect", revoked.kind)
        assertEquals("access_denied", query(assertNotNull(revoked.redirect))["error"])
    }

    @Test fun pollReturnsPendingWhenNotDecidedWithinPollWaitMs() = runBlocking<Unit> {
        val target = buildLongPollServer(pollWaitMs = 50L)
        val pendingId = startSignInOn(target)
        val waiting = target.poll(pendingId)
        assertEquals("pending", waiting.kind)
        assertEquals(pendingId, waiting.pendingId)
        assertEquals("Claude", waiting.clientName)

        assertNotNull(target.decide(pendingId, true))
        val done = target.poll(pendingId)
        assertEquals("redirect", done.kind)
        assertNotNull(query(assertNotNull(done.redirect))["code"])
    }

    @Test fun pollReturnsExpiredRedirectImmediatelyWhenPastApprovalTimeout() = runBlocking<Unit> {
        var fakeNow = 1_000_000L
        val target = buildLongPollServer(clockNow = { fakeNow })
        val pendingId = startSignInOn(target)
        fakeNow += AuthServer.APPROVAL_TIMEOUT_MS + 1
        val startedAt = System.nanoTime()
        val reply = target.poll(pendingId)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
        assertEquals("redirect", reply.kind)
        assertEquals("access_denied", query(assertNotNull(reply.redirect))["error"])
        assertTrue(elapsedMs < 2_000L, "expired poll waited $elapsedMs ms")
    }

    @Test fun pollCapsWaitToRemainingApprovalTime() = runBlocking<Unit> {
        var fakeNow = 1_000_000L
        val target = buildLongPollServer(clockNow = { fakeNow })
        val pendingId = startSignInOn(target)
        fakeNow += AuthServer.APPROVAL_TIMEOUT_MS - 40L
        val startedAt = System.nanoTime()
        val reply = target.poll(pendingId)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
        assertEquals("pending", reply.kind)
        assertTrue(elapsedMs < 2_000L, "remaining-time poll waited $elapsedMs ms")
    }

    @Test fun ownerChoicesAreSavedBeforeLongPollingBrowserGetsTheCode() = runBlocking<Unit> {
        val target = buildLongPollServer()
        val pendingId = startSignInOn(target)
        val waiting = async(Dispatchers.Default) { target.poll(pendingId) }
        delay(30)
        var wasWaitingDuringSave = false
        val connection = assertNotNull(target.decide(pendingId, true) {
            assertEquals(it, store.connection(it.id))
            wasWaitingDuringSave = waiting.isActive
        })
        val reply = waiting.await()
        assertTrue(wasWaitingDuringSave)
        assertEquals("redirect", reply.kind)
        assertNotNull(query(assertNotNull(reply.redirect))["code"])
        assertNotNull(store.connection(connection.id))
    }

    @Test fun everyPollWaitingOnOneSignInGetsTheSameCodeAndTheHandBackIsRecordedOnce() = runBlocking<Unit> {
        val audit = mutableListOf<String>()
        val target = buildLongPollServer(audit = audit)
        val pendingId = startSignInOn(target)
        val abandoned = async(Dispatchers.Default) { target.poll(pendingId) }
        val reloaded = async(Dispatchers.Default) { target.poll(pendingId) }
        delay(30)
        assertNotNull(target.decide(pendingId, true))
        val replies = listOf(abandoned.await(), reloaded.await())
        assertEquals(listOf("redirect", "redirect"), replies.map { it.kind })
        assertEquals(1, replies.map { it.redirect }.toSet().size)
        assertNotNull(query(assertNotNull(replies.first().redirect))["code"])
        assertEquals(listOf("signin.handed_back:ok:Claude: the sign-in page picked up the answer"), audit)
    }

    @Test fun aPollAfterTheCodeWasPickedUpGetsTheSameCodeUntilTheCodeExpires() = runBlocking<Unit> {
        val audit = mutableListOf<String>()
        var fakeNow = 1_000_000L
        val target = buildLongPollServer(clockNow = { fakeNow }, audit = audit)
        val pendingId = startSignInOn(target)
        assertNotNull(target.decide(pendingId, true))
        val first = target.poll(pendingId)
        fakeNow += AuthServer.CODE_TTL_MS
        assertEquals(first, target.poll(pendingId))
        assertNotNull(query(assertNotNull(first.redirect))["code"])
        assertEquals(1, audit.size)
    }

    @Test fun aDecidedSignInWhoseCodeHasExpiredAnswersThatItHasExpired() = runBlocking<Unit> {
        var fakeNow = 1_000_000L
        val target = buildLongPollServer(clockNow = { fakeNow })
        val pendingId = startSignInOn(target)
        assertNotNull(target.decide(pendingId, true))
        fakeNow += AuthServer.CODE_TTL_MS + 1
        val expired = target.poll(pendingId)
        assertEquals("error", expired.kind)
        assertEquals("This sign-in has expired. Start again from your app.", expired.message)
    }
}

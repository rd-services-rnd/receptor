package receptor.server.hosted

import receptor.core.auth.hostedRef
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.auth.AuthServer
import receptor.core.auth.SignInPath
import receptor.core.auth.SignInSource
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayUsageLimit
import receptor.core.http.BodyLimit
import receptor.core.sha256B64Url
import receptor.server.http.HttpConfig
import receptor.server.http.testHosts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val REPORT_WAIT_MS = 5_000L

class GatewayLinkTest : GatewayLinkFixture() {
    @Test fun `disconnecting sends the ended grant on the enrolled socket`() = gateway {
        val token = signIn()
        toPhone.send(request(id(51), token, "tools/list"))
        assertEquals(200, awaitReply(id(51)).status)
        val connection = auth.connections().single()
        auth.revoke(connection.id)
        val pending = auth.acknowledgeAndListEnded(emptySet())
        assertTrue(link.sendConnectionEnded(pending.single()))
        val frame = fromPhone.receive()
        assertEquals("connection_ended", frame.getValue("t").jsonPrimitive.content)
        assertEquals(connection.hostedRef(), frame.getValue("ref").jsonPrimitive.content)
        assertTrue(auth.acknowledgeAndListEnded(pending).isEmpty())
    }

    @Test fun `collected sign-ins are listed only once the relay says it reports them`() = gateway {
        assertNull(link.readyConnections.value)
        val prefix = "0123456789ab.${"c".repeat(32)}."
        toPhone.send("""{"t":"route","prefix":"$prefix","connectionReady":true}""")
        assertEquals(emptySet(), withTimeout(REPORT_WAIT_MS) { link.readyConnections.first { it != null } })
        toPhone.send("""{"t":"connection_ready","ref":"${"a".repeat(32)}"}""")
        assertEquals(listOf("a".repeat(32)), withTimeout(REPORT_WAIT_MS) { link.readyConnections.first { !it.isNullOrEmpty() } }?.map { it.value })
        toPhone.send("""{"t":"route","prefix":"$prefix"}""")
        assertNull(withTimeout(REPORT_WAIT_MS) { link.readyConnections.first { it == null } })
    }

    @Test fun `a second sign-in by the same agent is listed again after the first was passed on`() = gateway {
        val ready = """{"t":"connection_ready","ref":"${"a".repeat(32)}"}"""
        toPhone.send(ready)
        val first = withTimeout(REPORT_WAIT_MS) { link.readyConnections.first { !it.isNullOrEmpty() } }.orEmpty()
        link.forgetReported(first)
        assertEquals(emptySet(), link.readyConnections.value)
        toPhone.send(ready)
        assertEquals(first, withTimeout(REPORT_WAIT_MS) { link.readyConnections.first { !it.isNullOrEmpty() } })
    }

    @Test fun `signing out a hosted grant keeps its connection and refuses further calls`() = gateway {
        val access = signIn()
        val connection = auth.connections().single()
        val command = receptor.core.remote.RemoteNarrowing.parse("sign_out", connection.hostedRef())
        val signed = receptor.core.remote.P256TestSigner.sign(signingPair, receptor.core.remote.RelayPhoneId.parse(enrolment.id), 1, command)
        toPhone.send(frame(id(49), "POST", "/narrow", mapOf("content-type" to "application/json"), signed.toWire().toString()))
        assertEquals("""{"result":"applied"}""", awaitReply(id(49)).body)
        kotlin.test.assertNull(auth.connectionForGrant(connection.grant))
        assertEquals(connection, auth.connections().single())
        assertEquals("signin.ended", actions.last())
        kotlin.test.assertFalse(auth.isSignedIn(connection.id))
        toPhone.send(request(id(50), access, "tools/list"))
        assertEquals(401, awaitReply(id(50)).status)
    }

    @Test fun `approving a live reconnect keeps the previous grant until redemption`() = gateway {
        val access = signIn()
        val old = auth.connections().single()
        val tokens = exchangeReconnect(access, reconnectVerifier)
        assertEquals(200, tokens.status)
        val next = ReceptorJson.parseToJsonElement(tokens.body).jsonObject.getValue("access_token").jsonPrimitive.content
        assertEquals(old.id, auth.connections().single().id)
        kotlin.test.assertFalse(auth.applyToCurrentConnection(old.hostedRef()) { error("Stale revoke") })
        toPhone.send(request(id(43), access, "tools/list"))
        assertEquals(401, awaitReply(id(43)).status)
        toPhone.send(request(id(44), next, "tools/list"))
        assertEquals(200, awaitReply(id(44)).status)
    }

    @Test fun `a failed reconnect proof leaves the original grant usable`() = gateway {
        val access = signIn()
        val old = auth.connections().single()
        val refused = exchangeReconnect(access, "y".repeat(64))
        assertEquals(400, refused.status)
        assertEquals("invalid_grant", ReceptorJson.parseToJsonElement(refused.body).jsonObject.getValue("error").jsonPrimitive.content)
        assertEquals(old.grant, auth.connections().single().grant)
        toPhone.send(request(id(45), access, "tools/list"))
        assertEquals(200, awaitReply(id(45)).status)
    }

    private val reconnectVerifier = "x".repeat(64)

    private suspend fun exchangeReconnect(access: String, verifier: String): Reply {
        val old = auth.connections().single()
        val state = "d".repeat(32)
        val query = "response_type=code&client_id=${old.clientId}&code_challenge=${sha256B64Url(reconnectVerifier)}&code_challenge_method=S256&state=$state"
        val approval = mapOf("x-receptor-approval" to """{"id":"$state","name":"Pixel","ttlMs":180000,"connectionRef":"${old.hostedRef()}"}""")
        toPhone.send(frame(id(40), "GET", "/authorize?$query", approval))
        assertEquals(200, awaitReply(id(40)).status)
        val pending = pendings.last()
        val kept = auth.decide(pending.id, true, target = receptor.core.auth.SignInTarget.Replace(old.id))
        assertEquals(old.id, kept?.id)
        toPhone.send(request(id(41), access, "tools/list"))
        assertEquals(200, awaitReply(id(41)).status)
        val code = Regex("code=([^&]+)").find(auth.poll(pending.id).redirect!!)!!.groupValues[1]
        toPhone.send(frame(id(42), "POST", "/token", mapOf("content-type" to "application/x-www-form-urlencoded"),
            "grant_type=authorization_code&code=$code&client_id=${old.clientId}&code_verifier=$verifier"))
        return awaitReply(id(42))
    }

    @Test fun `an unnamed hosted sign in reports one refusal even with pairing open`() = gateway {
        toPhone.send(frame(id(1), "GET", "/authorize?client_id=https://client.example/doc"))
        val reply = awaitReply(id(1))
        assertEquals(400, reply.status)
        assertEquals("pairing_closed", reply.headers.text("x-receptor-refusal"))
        assertEquals(listOf("signin.refused"), actions)
        assertTrue(pendings.isEmpty())
    }

    @Test fun `the gateway refuses a key even when the public host matches`() = gateway {
        val origin = requireNotNull(receptor.core.connection.PublicOrigin.findDirect(gatewayBase) {})
        val key = requireNotNull(auth.createAccessKey(origin, "agent") { it() })
        toPhone.send(request(id(1), key.secret, "tools/list"))
        assertEquals(401, awaitReply(id(1)).status)
    }

    @Test fun `a request with no token is challenged with the gateway's own address`() = gateway {
        toPhone.send(request(id(1), null, "tools/list"))
        val reply = awaitReply(id(1))
        assertEquals(401, reply.status)
        assertTrue(reply.headers.text("www-authenticate")!!.contains("resource_metadata=\"$gatewayBase/.well-known/oauth-protected-resource/mcp\""))
    }

    @Test fun `a token issued for another address is refused through the gateway`() = gateway {
        toPhone.send(request(id(2), signIn("http://localhost/mcp"), "tools/list"))
        val reply = awaitReply(id(2))
        assertEquals(401, reply.status)
        assertTrue(reply.body.contains("invalid_token"))
    }

    @Test fun `a JSON request is answered by the same MCP server`() = gateway {
        toPhone.send(request(id(3), signIn(), "tools/call", execParams("echo gateway"), "exec"))
        val reply = awaitReply(id(3))
        assertEquals(200, reply.status)
        assertTrue(reply.headers.text("content-type")!!.startsWith("application/json"))
        val result = ReceptorJson.parseToJsonElement(reply.body).jsonObject["result"]!!.jsonObject
        assertTrue(result.toString().contains("gateway"), result.toString())
    }

    @Test fun `a streamed request comes back as event-stream chunks`() = gateway {
        toPhone.send(request(id(4), signIn(), "tools/call", execParams("echo streamed"), "exec", sse = true))
        val reply = awaitReply(id(4))
        assertEquals(200, reply.status)
        assertEquals("text/event-stream", reply.headers.text("content-type"))
        assertTrue(reply.chunks.all { it.startsWith("event: message\ndata: ") && it.endsWith("\n\n") }, reply.chunks.toString())
        assertTrue(reply.body.contains("streamed"))
    }

    @Test fun `a cancelled request sends nothing more, and the next request is still answered`() = gateway {
        val token = signIn()
        toPhone.send(request(id(5), token, "tools/call", execParams("sleep 3; echo late"), "exec", sse = true))
        assertEquals("head", nextFrameFor(id(5), 20_000)!!.text("t"))
        toPhone.send("""{"t":"cancel","id":"${id(5)}"}""")
        assertNull(nextFrameFor(id(5), 4_500))
        toPhone.send(request(id(6), token, "tools/call", execParams("echo after"), "exec"))
        assertEquals(200, awaitReply(id(6)).status)
    }

    @Test fun `a body over the MCP limit is refused as too large`() = gateway {
        val body = "x".repeat(BodyLimit.MCP.maxBytes.toInt() + 1)
        toPhone.send(request(id(7), signIn(), "tools/list", body = body))
        val reply = awaitReply(id(7))
        assertEquals(413, reply.status)
    }

    @Test fun `a request id that is already running is not started twice`() = gateway {
        val token = signIn()
        toPhone.send(request(id(8), token, "tools/call", execParams("sleep 1; echo once"), "exec"))
        toPhone.send(request(id(8), token, "tools/call", execParams("echo twice"), "exec"))
        val reply = awaitReply(id(8))
        assertTrue(reply.body.contains("once") && !reply.body.contains("twice"), reply.body)
        assertNull(nextFrameFor(id(8), 2_000))
    }

    @Test fun `a paused gateway sign-in never fetches client metadata`() {
        val fetched = mutableListOf<String>()
        val paused = object : receptor.core.auth.Authority by auth {
            override suspend fun available() = false
        }
        val config = HttpConfig(mcp, paused, recordInputFailure = {}, allowedHosts = { testHosts() },
            fetchClientMetadata = { fetched += it; null })
        gateway(config) {
            toPhone.send(frame(id(20), "GET", "/authorize?client_id=https://client.example/doc"))
            val page = awaitReply(id(20))
            assertEquals(400, page.status)
            assertTrue(page.body.contains(AuthServer.PAIRING_CLOSED))
            assertEquals(emptyList(), fetched)
        }
    }

    @Test fun `only a matching gateway request names a phone and replay cannot open a second prompt`() = gateway {
        val clientId = auth.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("http://localhost:5555/callback"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val state = "a".repeat(32)
        val query = "response_type=code&client_id=$clientId&code_challenge=${sha256B64Url("v".repeat(64))}&code_challenge_method=S256&state=$state"
        val header = mapOf("x-receptor-approval" to """{"id":"$state","name":"Pixel","ttlMs":180000}""")
        for (i in 1..2) {
            toPhone.send(frame(id(i), "GET", "/authorize?$query", header))
            assertEquals(if (i == 1) 200 else 400, awaitReply(id(i)).status)
        }
        assertEquals("Pixel", pendings.single().phoneName)
    }

    @Test fun `an agent signs in through the gateway with the phone's own OAuth server`() = gateway {
        val clientId = auth.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("http://localhost:5555/callback"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val verifier = "v".repeat(64)
        val query = "response_type=code&client_id=$clientId&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcallback" +
            "&code_challenge=${sha256B64Url(verifier)}&code_challenge_method=S256&state=${"b".repeat(32)}&resource=${java.net.URLEncoder.encode("$gatewayBase/mcp", Charsets.UTF_8)}"
        toPhone.send(frame(id(19), "GET", "/authorize?$query"))
        assertEquals(400, awaitReply(id(19)).status)
        val approval = mapOf("x-receptor-approval" to """{"id":"${"b".repeat(32)}","name":"Pixel","ttlMs":180000}""")
        toPhone.send(frame(id(20), "GET", "/authorize?$query", approval))
        val page = awaitReply(id(20))
        assertEquals(200, page.status)
        assertTrue(page.body.contains("Approve on your phone"))
        assertEquals("DENY", page.headers.text("x-frame-options"))

        assertEquals(SignInPath.ReceptorAddress, pendings.single().path)
        assertEquals(gatewayBase, pendings.single().issuer)
        auth.decide(pendings.last().id, true)
        toPhone.send(frame(id(21), "GET", "/authorize/wait?id=${pendings.last().id}"))
        val done = awaitReply(id(21))
        assertEquals(302, done.status)
        val location = done.headers.text("location")!!
        assertTrue(location.contains("iss=${java.net.URLEncoder.encode(gatewayBase, Charsets.UTF_8)}"), location)
        val code = Regex("code=([^&]+)").find(location)!!.groupValues[1]

        val form = mapOf("content-type" to "application/x-www-form-urlencoded")
        val member = form + ("x-receptor-device-sets" to "1")
        toPhone.send(frame(id(22), "POST", "/token", member,
            "grant_type=authorization_code&code=$code&client_id=$clientId&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcallback&code_verifier=$verifier"))
        val tokens = awaitReply(id(22))
        assertEquals(200, tokens.status, tokens.body)
        assertEquals("no-store", tokens.headers.text("cache-control"))
        val issued = ReceptorJson.parseToJsonElement(tokens.body).jsonObject

        toPhone.send(request(id(23), issued["access_token"]!!.jsonPrimitive.content, "tools/list"))
        assertEquals(200, awaitReply(id(23)).status)

        toPhone.send(frame(id(24), "POST", "/token", member,
            "grant_type=refresh_token&refresh_token=${issued["refresh_token"]!!.jsonPrimitive.content}&client_id=$clientId"))
        val refreshed = awaitReply(id(24))
        assertEquals(200, refreshed.status)
        val ref = issued.getValue("connection_ref").jsonPrimitive.content
        assertTrue(ref.isNotEmpty())
        val rotated = ReceptorJson.parseToJsonElement(refreshed.body).jsonObject
        assertEquals(ref, rotated.getValue("connection_ref").jsonPrimitive.content)
        toPhone.send(frame(id(32), "POST", "/token", form,
            "grant_type=refresh_token&refresh_token=${rotated.getValue("refresh_token").jsonPrimitive.content}&client_id=$clientId"))
        val single = awaitReply(id(32))
        assertEquals(200, single.status)
        assertTrue("connection_ref" !in ReceptorJson.parseToJsonElement(single.body).jsonObject)
    }

    @Test fun `a path the phone doesn't serve over the gateway is not found`() = gateway {
        toPhone.send(frame(id(25), "POST", "/register", body = "{}"))
        assertEquals(404, awaitReply(id(25)).status)
        toPhone.send(frame(id(26), "GET", "/mcp"))
        assertEquals(404, awaitReply(id(26)).status)
    }

    @Test fun `the relay's usage line reaches the phone once, and requests are still answered`() = gateway {
        toPhone.send("""{"t":"limit","limit":"requests-per-day","used":2000,"allowed":2000,"resetsInSeconds":60}""")
        assertEquals(GatewayUsageLimit(GatewayUsageLimit.Limit.REQUESTS_PER_DAY, 2000, 2000, 60), withTimeout(10_000) { usageLimits.receive() })
        toPhone.send(request(id(40), null, "tools/list"))
        assertEquals(401, awaitReply(id(40)).status)
        assertTrue(usageLimits.isEmpty)
    }

    @Test fun `a link code is asked for with the phone's own enrolment`() = gateway {
        assertEquals(GatewayLinkCode.Issued("ABCD-EFGH-JKMN", 600), link.createLinkCode())
        assertEquals(listOf<String?>("Bearer ${enrolment.id}.${enrolment.secret}"), linkCodeBearers)
    }

    private val directBase = "https://direct.example.test"

    private suspend fun approveDirectCode(): Pair<String, String> {
        val clientId = auth.register(buildJsonObject {
            put("client_name", "Claude")
            put("redirect_uris", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("http://localhost:5555/callback"))))
        }).body["client_id"]!!.jsonPrimitive.content
        val pendingId = auth.authorize(mapOf(
            "response_type" to "code", "client_id" to clientId, "redirect_uri" to "http://localhost:5555/callback",
            "code_challenge" to sha256B64Url("v".repeat(64)), "code_challenge_method" to "S256",
        ), null, directBase, "$directBase/mcp", SignInSource.ofPeer("localhost")).pendingId!!
        auth.decide(pendingId, true)
        return clientId to Regex("code=([^&]+)").find(auth.poll(pendingId).redirect!!)!!.groupValues[1]
    }

    private val form = mapOf("content-type" to "application/x-www-form-urlencoded")

    @Test fun `a code issued on the direct address can't be exchanged through the gateway`() = gateway {
        val (clientId, code) = approveDirectCode()
        toPhone.send(frame(id(30), "POST", "/token", form,
            "grant_type=authorization_code&code=$code&client_id=$clientId&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcallback&code_verifier=${"v".repeat(64)}"))
        val reply = awaitReply(id(30))
        assertEquals(400, reply.status, reply.body)
        assertTrue(reply.body.contains("invalid_grant"))
    }

    @Test fun `a refresh token issued on the direct address can't be refreshed through the gateway`() = gateway {
        val (clientId, code) = approveDirectCode()
        val refresh = auth.token(mapOf(
            "grant_type" to "authorization_code", "code" to code, "client_id" to clientId,
            "redirect_uri" to "http://localhost:5555/callback", "code_verifier" to "v".repeat(64),
        ), null, "$directBase/mcp").body["refresh_token"]!!.jsonPrimitive.content
        toPhone.send(frame(id(31), "POST", "/token", form, "grant_type=refresh_token&refresh_token=$refresh&client_id=$clientId"))
        val reply = awaitReply(id(31))
        assertEquals(400, reply.status, reply.body)
        assertTrue(reply.body.contains("invalid_grant"))
    }
}

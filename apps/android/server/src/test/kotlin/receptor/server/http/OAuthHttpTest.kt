package receptor.server.http

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.auth.AuthReply
import receptor.core.auth.AuthServer
import receptor.core.auth.Authority
import receptor.core.auth.AuthorizeReply
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.PairingWindow
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInSource
import receptor.core.mcp.McpServer
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolHost
import receptor.core.sha256B64Url
import receptor.core.testIds
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OAuthHttpTest {
    private class Capture : Authority {
        val calls = mutableListOf<List<Any?>>()
        override suspend fun register(metadata: JsonObject, source: SignInSource): AuthReply {
            calls += listOf("register", metadata)
            return AuthReply(201, metadata)
        }
        override suspend fun authorize(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String, source: SignInSource): AuthorizeReply {
            calls += listOf("authorize", params, clientMetadata, issuer, resource, source)
            return AuthServer.pageError(AuthServer.APP_NOT_SET_UP)
        }
        override suspend fun poll(pendingId: String, issuer: String?): AuthorizeReply {
            calls += listOf("poll", pendingId)
            return AuthorizeReply("error", message = "Captured")
        }
        override suspend fun token(form: Map<String, String>, basic: Pair<String, String>?, resource: String): AuthReply {
            calls += listOf("token", form, basic, resource)
            return AuthReply(200, buildJsonObject {})
        }
        override suspend fun check(accessToken: String, resource: String): Principal? = null
    }
    private val capture = Capture()
    private val mcp = McpServer(object : ToolHost {
        override fun tools(principal: receptor.core.mcp.Principal) = emptyList<receptor.core.mcp.ToolDef>()
        override suspend fun call(name: String, arguments: JsonObject, context: receptor.core.mcp.ToolContext) = receptor.core.mcp.ToolResult.text("")
    }, "test", "test", { "test" }, {})
    private fun config() = HttpConfig(mcp, capture, recordInputFailure = {}, allowedHosts = { testHosts() })
    private fun basic(value: String) = "Basic " + Base64.getEncoder().encodeToString(value.toByteArray())

    @Test fun dashboardActivityIsServedOnlyOverTheGatewayNeverOnThePhonesOwnAddress() = testApplication {
        application { receptorModule(config()) }
        assertEquals(404, client.get("/activity").status.value)
    }

    @Test fun dashboardConnectionHealthIsServedOnlyOverTheGatewayNeverOnThePhonesOwnAddress() = testApplication {
        application { receptorModule(config()) }
        assertEquals(404, client.get("/health").status.value)
    }

    @Test fun dashboardNarrowingIsServedOnlyOverTheGatewayNeverOnThePhonesOwnAddress() = testApplication {
        application { receptorModule(config()) }
        assertEquals(404, client.post("/narrow") { setBody("""{"seq":1,"kind":"pause","ref":"","signature":"x"}""") }.status.value)
        assertEquals(404, client.get("/narrow").status.value)
    }

    @Test fun registrationRejectsNonObjectsBeforeAuthorityAndKeepsCacheHeaders() = testApplication {
        application { receptorModule(config()) }
        for (body in listOf("", "{", "null", "[]", "false", "17", "\"x\"")) {
            val response = client.post("/register") { setBody(body) }
            assertEquals(400, response.status.value)
            assertEquals("""{"error":"invalid_client_metadata","error_description":"Body must be a JSON object"}""", response.bodyAsText())
            assertEquals(null, response.headers[HttpHeaders.CacheControl])
        }
        assertTrue(capture.calls.isEmpty())
        val response = client.post("/register") { setBody("""{"unknown":true}""") }
        assertEquals(201, response.status.value)
        assertEquals("""{"unknown":true}""", response.bodyAsText())
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals("no-cache", response.headers[HttpHeaders.Pragma])
    }

    @Test fun queryAndFormKeepFirstValuesEmptyValuesAndUnknownKeys() = testApplication {
        application { receptorModule(config()) }
        client.get("/authorize?client_id=first&client_id=second&scope=a+b&empty=&unknown=%2B")
        assertEquals(listOf("authorize", mapOf("client_id" to "first", "scope" to "a b", "empty" to "", "unknown" to "+"), null, "http://localhost", "http://localhost/mcp", SignInSource.ofPeer("localhost")), capture.calls.single())
        capture.calls.clear()
        client.post("/token") { setBody("client_id=first&client_id=second&empty=&unknown=%2B&scope=a+b") }
        assertEquals(listOf("token", mapOf("client_id" to "first", "empty" to "", "unknown" to "+", "scope" to "a+b"), null, "http://localhost/mcp"), capture.calls.single())
        capture.calls.clear()
        assertEquals(400, client.get("/authorize/wait").status.value)
        assertTrue(capture.calls.isEmpty())
        client.get("/authorize/wait?id=&id=ignored")
        assertEquals(listOf("poll", ""), capture.calls.single())
    }

    @Test fun aDirectSignInIsNeverAnsweredInJsonWhateverItAccepts() = testApplication {
        application { receptorModule(config()) }
        for (path in listOf("/authorize?client_id=first", "/authorize/wait?id=p1", "/authorize/wait")) {
            val page = client.get(path)
            val named = client.get(path) { header(HttpHeaders.Accept, "application/json") }
            assertEquals(page.status, named.status, path)
            assertEquals("text/html; charset=UTF-8", named.headers[HttpHeaders.ContentType], path)
            assertEquals(page.bodyAsText(), named.bodyAsText(), path)
            assertEquals(page.headers.names(), named.headers.names(), path)
        }
    }

    @Test fun basicCredentialsKeepDecodingFallbackAndMalformedEscapeFailure() = testApplication {
        application { receptorModule(config()) }
        val cases = listOf(
            null to null, "Bearer token" to null, "Basic !" to null, basic("no separator") to null,
            basic(":") to ("" to ""), basic("a:b:c") to ("a" to "b:c"),
            basic("a%3Ab:c+d%2B") to ("a:b" to "c d+"), basic("name:secret").lowercase().take(6) + basic("name:secret").drop(6) to ("name" to "secret"),
        )
        for ((header, expected) in cases) {
            capture.calls.clear()
            val response = client.post("/token") { setBody("client_id=form"); header?.let { header(HttpHeaders.Authorization, it) } }
            assertEquals(200, response.status.value)
            assertEquals(expected, capture.calls.single()[2])
        }
        capture.calls.clear()
        val failed = client.post("/token") { header(HttpHeaders.Authorization, basic("%:secret")); setBody("client_id=form") }
        assertEquals(500, failed.status.value)
        assertTrue(capture.calls.isEmpty())
    }

    @Test fun blockedPairingReturnsTheSamePageWithoutFetchingMetadata() = testApplication {
        val clock = Clock { 1000 }
        val pairing = PairingWindow(clock)
        var gate: String? = null
        val auth = AuthServer(MemoryOAuthStore(), clock, {}, gate = { gate }, recordInputFailure = {}, ids = testIds(), pairing = pairing)
        val fetched = mutableListOf<String>()
        application {
            receptorModule(HttpConfig(mcp, auth, recordInputFailure = {}, allowedHosts = { testHosts() },
                fetchClientMetadata = { fetched += it; null }))
        }
        val closed = client.get("/authorize").bodyAsText()
        assertTrue(closed.contains(AuthServer.PAIRING_CLOSED))
        val url = "https://client.example/doc"
        suspend fun checkClosed() {
            val response = client.get("/authorize?client_id=$url")
            assertEquals(400, response.status.value)
            assertEquals(closed, response.bodyAsText())
            assertEquals(emptyList(), fetched)
        }
        checkClosed()
        pairing.hold()
        gate = "Paused"
        checkClosed()
        gate = null
        client.get("/authorize?client_id=$url")
        assertEquals(listOf(url), fetched)
    }

    @Test fun onlyLowercaseHttpsClientIdsRetryWithFetchedMetadata() = testApplication {
        val fetched = mutableListOf<String>()
        val metadata = buildJsonObject {}
        application { receptorModule(HttpConfig(mcp, capture, recordInputFailure = {}, allowedHosts = { testHosts() }, fetchClientMetadata = { fetched += it; metadata })) }
        for (id in listOf("https://client.example/doc", "HTTPS://client.example/doc", "http://client.example/doc", "")) {
            capture.calls.clear()
            client.get("/authorize?client_id=$id")
            val expected = if (id.startsWith("https://")) listOf(null, metadata) else listOf(null)
            assertEquals(expected, capture.calls.map { it[2] })
        }
        assertEquals(listOf("https://client.example/doc"), fetched)
    }

    @Test fun forwardedHeadersDoNotChangeTheBase() = testApplication {
        val events = mutableListOf<String>()
        application {
            receptorModule(HttpConfig(mcp, capture, recordInputFailure = {}, allowedHosts = { testHosts() }, onTraffic = { events += it.key }))
        }
        val cases = listOf(
            "https" to " client.example:443, ignored.example ",
            "HTTPS" to "CLIENT.example.",
            "https" to ",ignored.example",
            "http" to "client.example",
            "https " to "client.example",
        )
        for ((proto, host) in cases) {
            events.clear()
            val response = client.get("/") { header("X-Forwarded-Proto", proto); header("X-Forwarded-Host", host) }
            assertEquals("This is Receptor on your phone.\nTo connect an app, add this address to it:\nhttp://localhost/mcp\n", response.bodyAsText())
            assertEquals(emptyList<String>(), events)
        }
    }

    @Test fun directBaseComesFromTheAllowedHostAndNotFromForwardedScheme() = testApplication {
        application { receptorModule(config()) }
        val cases = listOf(
            Triple("https", "LOCALHOST", "http://localhost"),
            Triple("https", "localhost:80", "http://localhost"),
            Triple("strange", "127.0.0.1", "http://127.0.0.1"),
        )
        for ((proto, host, expected) in cases) {
            val response = client.get("/") { header("X-Forwarded-Proto", proto); header(HttpHeaders.Host, host) }
            assertEquals("This is Receptor on your phone.\nTo connect an app, add this address to it:\n$expected/mcp\n", response.bodyAsText())
        }
        for (host in listOf("client.example:443", "client.example", "localhost:8977", "localhost.evil.example", "")) {
            val response = client.get("/") { header("X-Forwarded-Proto", "https"); header(HttpHeaders.Host, host) }
            assertEquals(421, response.status.value, host)
        }
    }

    @Test fun droppedParsingFailuresRecordStableEventsWithoutRequestValues() = testApplication {
        val failures = mutableListOf<String>()
        application { receptorModule(HttpConfig(mcp, capture, recordInputFailure = failures::add, allowedHosts = { testHosts() })) }
        val registration = client.post("/register") { setBody("private malformed body") }
        assertEquals(400, registration.status.value)
        assertEquals(listOf("Invalid OAuth client metadata JSON"), failures)
        failures.clear()
        val token = client.post("/token") {
            header(HttpHeaders.Authorization, "Basic private-invalid!")
            setBody("client_id=form")
        }
        assertEquals(200, token.status.value)
        assertEquals(listOf("Invalid OAuth Basic encoding"), failures)
        assertEquals(listOf("token", mapOf("client_id" to "form"), null, "http://localhost/mcp"), capture.calls.single())
    }

    private class ChunkedBody(private val sizeBytes: Int, private val fill: Byte) : OutgoingContent.WriteChannelContent() {
        override val contentType = ContentType.Application.Json
        override suspend fun writeTo(channel: ByteWriteChannel) {
            val chunk = ByteArray(8 * 1024) { fill }
            var left = sizeBytes
            while (left > 0) {
                val n = minOf(left, chunk.size)
                channel.writeFully(chunk, 0, n)
                left -= n
            }
        }
    }

    @Test fun unauthenticatedBodiesOver64KbAreRefusedBeforeTheAuthority() = testApplication {
        application { receptorModule(config()) }
        val over = 64 * 1024 + 1
        val declared = client.post("/register") { setBody("{\"client_name\":\"" + "a".repeat(over) + "\"}") }
        assertEquals(413, declared.status.value)
        assertEquals(413, client.post("/register") { setBody(ChunkedBody(over, ' '.code.toByte())) }.status.value)
        assertEquals(413, client.post("/token") { setBody("client_id=" + "a".repeat(over)) }.status.value)
        assertEquals(413, client.post("/token") { setBody(ChunkedBody(over, 'a'.code.toByte())) }.status.value)
        assertEquals(emptyList(), capture.calls)
        val within = client.post("/token") { setBody(ChunkedBody(64 * 1024, 'a'.code.toByte())) }
        assertEquals(200, within.status.value)
        assertEquals("token", capture.calls.single()[0])
    }

    @Test fun authorizeNeverFetchesClientMetadataFromAPrivateAddress() = testApplication {
        val opened = mutableListOf<String>()
        val fetch = ClientMetadataFetch({}, resolve = { listOf(java.net.InetAddress.getByName("100.100.100.100")) }, open = { opened += it.toString(); error("unused") })
        application { receptorModule(HttpConfig(mcp, capture, recordInputFailure = {}, allowedHosts = { testHosts() }, fetchClientMetadata = fetch::fetch)) }
        client.get("/authorize?client_id=https://tailnet-service.example/doc")
        assertEquals(listOf(null, JsonObject(emptyMap())), capture.calls.map { it[2] })
        assertEquals(emptyList(), opened)
    }

    @Test fun pendingAuthorizePageUsesOneSecondRefreshReceptorThemeMarkSpinnerAndStrictCsp() = testApplication {
        val pendingAuthority = object : Authority by capture {
            override suspend fun authorize(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String, source: SignInSource): AuthorizeReply =
                AuthorizeReply("pending", pendingId = "p&1", clientName = "Claude", matchNumber = "42")
        }
        application { receptorModule(HttpConfig(mcp, pendingAuthority, recordInputFailure = {}, allowedHosts = { testHosts() })) }

        val pending = client.get("/authorize?client_id=c1")
        assertEquals(200, pending.status.value)
        assertEquals("default-src 'none'; style-src 'unsafe-inline'", pending.headers["Content-Security-Policy"])
        assertEquals("DENY", pending.headers["X-Frame-Options"])
        assertEquals("no-referrer", pending.headers["Referrer-Policy"])
        val html = pending.bodyAsText()
        assertTrue(html.contains("""<meta http-equiv="refresh" content="1;url=/authorize/wait?id=p%261">"""), html)
        assertTrue(html.contains("--bg:#F0F0F0"))
        assertTrue(html.contains("--surface:#FFFFFF"))
        assertTrue(html.contains("--divider:#E2E2E2"))
        assertTrue(html.contains("--text:#1B1B1B"))
        assertTrue(html.contains("--text2:#5E5E5E"))
        assertTrue(html.contains("--ok:#1B7F4B"))
        assertTrue(html.contains("@media(prefers-color-scheme:dark)"))
        assertTrue(html.contains("--surface:#242424"))
        assertTrue(html.contains("--divider:#363636"))
        assertTrue(html.contains("max-width:440px"))
        assertTrue(html.contains("border-radius:16px"))
        assertTrue(html.contains("h1{font-size:20px;line-height:26px;font-weight:500;"))
        assertTrue(html.contains("<svg viewBox=\"24 24 60 60\""))
        assertTrue(html.contains("<span>Receptor</span>"))
        assertTrue(html.contains("tabular-nums"))
        assertTrue(html.contains("<h1>Approve on your phone</h1><p><b>Claude</b> wants to connect.</p><p>Choose this number on your phone.</p><p class=\"match\">42</p></main>"), html)
        assertTrue(html.contains(".match{color:var(--text);text-align:center;font-size:34px;line-height:40px;font-weight:500;letter-spacing:.14em}"), html)
        assertFalse(html.contains("Approve or decline"))
        assertFalse(html.contains("Waiting for your phone"))
        assertFalse(html.contains("spinner"))
        assertFalse(html.contains("<script", ignoreCase = true))

        val errorHtml = client.get("/authorize/wait").bodyAsText()
        assertFalse(errorHtml.contains("http-equiv=\"refresh\""))
        assertTrue(errorHtml.contains("<h1>Can&#39;t connect</h1><p>This sign-in link is incomplete. Start again from your app.</p>"), errorHtml)
        assertTrue(errorHtml.contains("<span>Receptor</span>"))
    }

    @Test fun everyPageThatStopsAnAgentConnectingIsTitledCantConnectAboveItsReason() = testApplication {
        var reason = ""
        val refusing = object : Authority by capture {
            override suspend fun authorize(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String, source: SignInSource): AuthorizeReply =
                AuthServer.pageError(reason)
        }
        application { receptorModule(HttpConfig(mcp, refusing, recordInputFailure = {}, allowedHosts = { testHosts() })) }
        for (each in listOf(AuthServer.PAIRING_CLOSED, AuthServer.INCOMPLETE_LINK, AuthServer.APP_NOT_SET_UP, AuthServer.RETURN_ADDRESS_CHANGED)) {
            reason = each
            val page = client.get("/authorize?client_id=c1")
            assertEquals(400, page.status.value)
            val html = page.bodyAsText()
            assertTrue(html.contains("<title>Can&#39;t connect · Receptor</title>"), html)
            assertTrue(html.contains("<h1>Can&#39;t connect</h1><p>${esc(each)}</p>"), html)
            assertFalse(html.contains("sign in", ignoreCase = true), html)
        }
    }

    @Test fun authorizeWaitLongPollsAndRedirectsImmediatelyWhenApproved() = testApplication {
        val clock = Clock { 1_000_000L }
        val pendings = mutableListOf<PendingAuthorization>()
        val pairing = PairingWindow(clock).apply { hold() }
        val auth = AuthServer(MemoryOAuthStore(), clock, onPending = { pendings += it }, recordInputFailure = {}, ids = testIds(), pairing = pairing)
        application { receptorModule(HttpConfig(mcp, auth, recordInputFailure = {}, allowedHosts = { testHosts() })) }

        val reg = json(client.post("/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"client_name":"Claude","redirect_uris":["http://localhost:5555/callback"]}""")
        }.bodyAsText())
        val clientId = reg["client_id"]!!.jsonPrimitive.content
        val page = client.get(
            "/authorize?response_type=code&client_id=$clientId&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcallback" +
                "&code_challenge=${sha256B64Url("v".repeat(64))}&code_challenge_method=S256&state=s1&resource=http%3A%2F%2Flocalhost%2Fmcp",
        )
        assertEquals(200, page.status.value)
        val pendingId = pendings.single().id

        val noFollow = createClient { followRedirects = false }
        val done = coroutineScope {
            val waiting = async { noFollow.get("/authorize/wait?id=$pendingId") }
            delay(40)
            auth.decide(pendingId, true)
            waiting.await()
        }
        assertEquals(302, done.status.value)
        assertTrue(done.headers[HttpHeaders.Location]!!.startsWith("http://localhost:5555/callback?code="))
    }
}

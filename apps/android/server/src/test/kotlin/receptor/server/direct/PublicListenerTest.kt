package receptor.server.direct

import receptor.core.Clock
import receptor.core.audit.AuditRateLimit
import receptor.core.connection.PublicOrigin
import receptor.core.sha256B64Url
import receptor.core.wire.TrafficPath
import receptor.server.http.EndToEndFixture
import receptor.server.http.HttpConfig
import receptor.server.http.LocalHttpServer
import receptor.server.http.json
import receptor.server.http.testHosts
import java.net.Socket
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class PublicListenerTest : EndToEndFixture() {
    private val origin = requireNotNull(PublicOrigin.findDirect("https://phone.example") {})
    private val other = requireNotNull(PublicOrigin.findDirect("https://other.example") {})
    private val traffic = mutableListOf<TrafficPath>()
    private val key = receptor.core.testIds().token()
    private val config = HttpConfig(mcp, auth, inputFailures::add, ::testHosts, onTraffic = traffic::add, addressCheckKey = { key })

    private fun request(target: String, host: String = origin.host, headers: String = "", body: String = "") =
        "$target HTTP/1.1\r\nHost: $host\r\nX-Forwarded-Host: forged.test\r\nX-Forwarded-Proto: http\r\n" +
            "${headers}Content-Length: ${body.toByteArray().size}\r\n\r\n$body"

    private fun send(port: Int, request: String) = Socket(LocalHttpServer.LOOPBACK, port).use {
        it.soTimeout = 5_000
        it.getOutputStream().write(request.toByteArray())
        it.getInputStream().readBytes().decodeToString()
    }

    private fun String.status() = substringAfter("HTTP/1.1 ").substringBefore(' ').toInt()
    private fun String.field(name: String) = json(substringAfter("\r\n\r\n")).getValue(name).jsonPrimitive.content

    @Test fun `only the direct bearer header admits an access key`() {
        val key = requireNotNull(auth.createAccessKey(origin, "agent") { it() })
        val token = key.secret
        PublicListener({ config }, origin, jobScope, inputFailures::add).use { listener ->
            val port = listener.bind(null, 0)
            val headers = "Authorization: Bearer $token\r\nMcp-Method: tools/list\r\nMCP-Protocol-Version: 2026-07-28\r\n"
            val body = """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""
            fun call(path: String, extra: String = headers, payload: String = body) =
                send(port, request("POST $path", headers = extra, body = payload)).status()
            assertEquals(200, call("/mcp"))
            assertEquals(400, call("/mcp?access_token=$token", ""))
            assertEquals(400, call("/mcp?x=1&x=%72${token.drop(1)}"))
            assertEquals(401, call("/mcp", "X-Api-Key: $token\r\n"))
            assertEquals(400, call("/token"))
            assertEquals(400, call("/token", "", "grant_type=refresh_token&refresh_token=$token"))
            auth.revoke(key.connection.id)
            assertEquals(401, call("/mcp"))
        }
    }

    @Test fun `discovery proves the address reaches this phone for the current check only`() {
        PublicListener({ config }, origin, jobScope, inputFailures::add).use { listener ->
            val port = listener.bind(null, 0)
            val reply = send(port, request("GET /.well-known/oauth-protected-resource?check=first"))
            val body = reply.substringAfter("\r\n\r\n")
            val proof = AddressCheck.proof(key, "first")
            assertEquals(AddressCheck.REACHED, AddressCheck.verify(body, origin, proof) {})
            assertEquals(AddressCheck.WRONG_HOST, AddressCheck.verify(body, other, proof) {})
            assertEquals(AddressCheck.WRONG_HOST, AddressCheck.verify(body, origin, AddressCheck.proof(key, "next")) {})
            assertEquals(AddressCheck.WRONG_HOST, AddressCheck.verify("{}", origin, proof) {})
        }
    }

    @Test fun `the public port admits only the exact host and browser origin and serves no file or control routes`() {
        PublicListener({ config }, origin, jobScope, inputFailures::add).use { listener ->
            val port = listener.bind(null, 0)
            fun get(host: String = origin.host, headers: String = "") =
                send(port, request("GET /.well-known/oauth-protected-resource", host, headers))
            for (host in listOf("localhost", "phone.example:443", "PHONE.EXAMPLE", other.host)) assertEquals(421, get(host).status())
            assertEquals(421, get(headers = "Host: phone.example\r\n").status())
            assertEquals(421, send(port, "GET / HTTP/1.1\r\n\r\n").status())
            assertEquals(403, get(headers = "Origin: null\r\n").status())
            assertEquals(403, get(headers = "Origin: ${origin.base}\r\nOrigin: ${other.base}\r\n").status())
            assertEquals("${origin.base}/mcp", get(headers = "Origin: ${origin.base}\r\n").field("resource"))
            for (path in listOf("/u/link", "/activity", "/health", "/narrow", "/")) {
                assertEquals(404, send(port, request("GET $path")).status())
            }
        }
    }

    @Test fun `the public listener refuses wildcard and Wi-Fi bindings`() {
        for (address in listOf("0.0.0.0", "192.168.1.2")) {
            assertFailsWith<IllegalArgumentException> { PublicListener({ config }, origin, jobScope, inputFailures::add).bind(address, 0) }
        }
    }

    @Test fun `chunked bodies reach the same registration handler and respect its limit`() {
        PublicListener({ config }, origin, jobScope, inputFailures::add).use { listener ->
            val port = listener.bind(null, 0)
            fun register(body: String): Int {
                val head = "POST /register HTTP/1.1\r\nHost: ${origin.host}\r\nTransfer-Encoding: chunked\r\n\r\n"
                return send(port, "$head${body.length.toString(16)}\r\n$body\r\n0\r\n\r\n").status()
            }
            assertEquals(201, register("""{"redirect_uris":["http://localhost:5454/callback"]}"""))
            assertEquals(413, register("x".repeat(65537)))
        }
    }

    @Test fun `a partial header loses its connection at the deadline`() {
        PublicListener({ config }, origin, jobScope, inputFailures::add, headerTimeoutMs = 500).use { listener ->
            open(listener.bind(null, 0), "GET /").use { assertEquals(-1, it.getInputStream().read()) }
        }
    }

    @Test fun `silent and unfinished connections in every place give way to the next request`() {
        PublicListener({ config }, origin, jobScope, inputFailures::add, headerTimeoutMs = 60_000).use { listener ->
            val port = listener.bind(null, 0)
            val unfinishedBody = "POST /register HTTP/1.1\r\nHost: ${origin.host}\r\nContent-Length: 100\r\n\r\n{"
            val holders = List(PublicListener.MAX_STRANGERS) { open(port, if (it % 2 == 0) "" else unfinishedBody) }
            Thread.sleep(300)
            repeat(3) { assertEquals(200, send(port, request("GET /.well-known/openid-configuration")).status()) }
            holders.forEach(Socket::close)
        }
    }

    @Test fun `an agent that is still sending keeps its place when strangers fill theirs`() {
        val token = requireNotNull(auth.createAccessKey(origin, "agent") { it() }).secret
        PublicListener({ config }, origin, jobScope, inputFailures::add, maxStrangers = 1).use { listener ->
            val port = listener.bind(null, 0)
            val body = """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""
            val headers = "Authorization: Bearer $token\r\nMcp-Method: tools/list\r\nMCP-Protocol-Version: 2026-07-28\r\n"
            open(port, request("POST /mcp", headers = headers, body = body).dropLast(1)).use { agent ->
                Thread.sleep(300)
                open(port, "").use { Thread.sleep(300) }
                assertEquals(200, send(port, request("GET /.well-known/openid-configuration")).status())
                agent.getOutputStream().write(body.takeLast(1).toByteArray())
                assertEquals(200, agent.getInputStream().readBytes().decodeToString().status())
            }
        }
    }

    @Test fun `failed requests from strangers never stop a sign-in`() {
        PublicListener({ config }, origin, jobScope, inputFailures::add).use { listener ->
            val port = listener.bind(null, 0)
            repeat(40) {
                assertEquals(404, send(port, request("GET /none")).status())
                assertEquals(400, send(port, request("POST /register", body = "bad")).status())
            }
            assertEquals(200, send(port, request("GET /.well-known/openid-configuration")).status())
            assertEquals(201, send(port, request("POST /register", body = """{"redirect_uris":["http://localhost:5454/callback"]}""")).status())
        }
    }

    @Test fun `strangers can make the phone look up only so many apps a minute`() {
        var now = 0L
        val fetched = mutableListOf<String>()
        val counted = HttpConfig(mcp, auth, inputFailures::add, ::testHosts, fetchClientMetadata = { fetched += it; null })
        val lookups = AuditRateLimit(2, PublicListener.WINDOW_MS, Clock { now })
        PublicListener({ counted }, origin, jobScope, inputFailures::add, appLookups = lookups).use { listener ->
            val port = listener.bind(null, 0)
            fun signIn() = send(port, request("GET /authorize?response_type=code&client_id=https%3A%2F%2Fapp.example%2Fclient&code_challenge=${sha256B64Url("v".repeat(64))}&code_challenge_method=S256"))
            repeat(3) { signIn() }
            assertEquals(2, fetched.size)
            assertEquals(1, inputFailures.count { it == "Public app lookups over the limit" })
            now += PublicListener.WINDOW_MS
            signIn()
            assertEquals(3, fetched.size)
        }
    }

    private fun open(port: Int, sent: String) = Socket(LocalHttpServer.LOOPBACK, port).apply {
        soTimeout = 3_000
        getOutputStream().write(sent.toByteArray())
    }

    @Test fun `TLS sign-in binds codes refresh and MCP to one address and honours revocation under load`() {
        PublicListener({ config }, origin, jobScope, inputFailures::add).use { listener ->
            PublicListener({ config }, other, jobScope, inputFailures::add).use { alternate ->
                DirectTlsProxy(origin.host).use { proxy ->
                    val port = listener.bind(null, 0)
                    val wrong = alternate.bind(null, 0)
                    fun call(path: String, body: String = "", headers: String = "") =
                        proxy.send(port, request(path, headers = headers, body = body))
                    fun replay(path: String, body: String, headers: String = "") =
                        send(wrong, request(path, other.host, headers, body))
                    assertEquals(origin.base, call("GET /.well-known/oauth-authorization-server").field("issuer"))
                    val challenge = call("POST /mcp")
                    assertEquals(401, challenge.status())
                    assertTrue(challenge.contains("resource_metadata=\"https://phone.example/.well-known/oauth-protected-resource/mcp\""))
                    val client = call("POST /register", """{"client_name":"Agent","redirect_uris":["http://localhost:5555/callback"]}""").field("client_id")
                    val verifier = "v".repeat(64)
                    val page = call("GET /authorize?response_type=code&client_id=$client&code_challenge=${sha256B64Url(verifier)}&code_challenge_method=S256&state=test")
                    assertEquals(200, page.status())
                    val pending = pendings.single()
                    assertEquals(origin.base, pending.issuer)
                    val connection = auth.decide(pending.id, true)!!
                    val poll = "GET /authorize/wait?id=${pending.id}"
                    assertEquals(400, replay(poll, "").status())
                    val redirect = call(poll)
                    assertEquals(302, redirect.status())
                    assertTrue(redirect.contains("iss=https%3A%2F%2Fphone.example"))
                    val code = Regex("code=([^&]+)").find(redirect)!!.groupValues[1]
                    val redeem = "grant_type=authorization_code&code=$code&client_id=$client&code_verifier=$verifier"
                    assertEquals(400, replay("POST /token", redeem).status())
                    val tokens = call("POST /token", redeem)
                    val refresh = "grant_type=refresh_token&client_id=$client&refresh_token=${tokens.field("refresh_token")}"
                    assertEquals(400, replay("POST /token", refresh).status())
                    repeat(40) { assertEquals(401, call("POST /mcp").status()) }
                    val access = call("POST /token", refresh).field("access_token")
                    val headers = "Authorization: Bearer $access\r\nMcp-Method: tools/list\r\nMCP-Protocol-Version: 2026-07-28\r\n"
                    val listTools = """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""
                    assertEquals(401, replay("POST /mcp", listTools, headers).status())
                    assertEquals(200, call("POST /mcp", listTools, headers).status())
                    auth.revoke(connection.id)
                    assertEquals(401, call("POST /mcp", listTools, headers).status())
                    assertEquals(listOf(TrafficPath.PUBLIC), traffic)
                }
            }
        }
    }
}

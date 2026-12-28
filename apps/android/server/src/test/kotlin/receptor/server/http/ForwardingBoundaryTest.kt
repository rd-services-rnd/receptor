package receptor.server.http

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import receptor.core.wire.ExecMode
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.plugins.mutableOriginConnectionPoint
import io.ktor.server.request.header
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.auth.AuthReply
import receptor.core.auth.Authority
import receptor.core.auth.AuthorizeReply
import receptor.core.http.HostAllowList
import receptor.core.mcp.McpServer
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolDef
import receptor.core.mcp.ToolHost
import receptor.core.mcp.ToolResult
import receptor.core.wire.TrafficPath
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.auth.SignInSource

class ForwardingBoundaryTest {
    private val authority = object : Authority {
        override suspend fun register(metadata: JsonObject, source: SignInSource): AuthReply = error("unused")
        override suspend fun authorize(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String, source: SignInSource): AuthorizeReply = error("unused")
        override suspend fun poll(pendingId: String, issuer: String?): AuthorizeReply = error("unused")
        override suspend fun token(form: Map<String, String>, basic: Pair<String, String>?, resource: String): AuthReply = error("unused")
        override suspend fun check(accessToken: String, resource: String): Principal? =
            if (accessToken == GOOD_TOKEN) Principal("c1", "client", "Agent", "grant", ExecMode.RECEPTOR) else null
    }
    private val mcp = McpServer(object : ToolHost {
        override fun tools(principal: receptor.core.mcp.Principal) = emptyList<ToolDef>()
        override suspend fun call(name: String, arguments: JsonObject, context: ToolContext) = ToolResult.text("")
    }, "test", "test", { "test" }, {})

    private fun ApplicationTestBuilder.serveToPeers(hosts: HostAllowList, events: MutableList<String>) = application {
        intercept(ApplicationCallPipeline.Plugins) {
            call.mutableOriginConnectionPoint.remoteAddress = call.request.header("Test-Peer")!!
        }
        receptorModule(HttpConfig(mcp, authority, recordInputFailure = {}, allowedHosts = { events += "allowedHosts"; hosts },
            onTraffic = { events += "traffic:${it.key}" },
        ))
    }

    @Test fun forwardedHeadersNeverChangeTheBaseOrTheTrafficPath() = testApplication {
        val events = mutableListOf<String>()
        serveToPeers(testHosts(), events)
        val tailnetPeers = setOf("100.64.0.9", "100.127.255.255")
        val peers = listOf("localhost", "127.0.0.1", "100.64.0.9", "100.127.255.255", "100.127.999.999", "192.168.0.1")
        val hosts = listOf<String?>(null, "", "client.example:443", "localhost", " client.example:8443, ignored.example ", ",ignored.example")
        val protos = listOf<String?>(null, "https", "HTTPS", "https ")
        for (peer in peers) for (proto in protos) for (host in hosts) {
            events.clear()
            val response = client.get("/") {
                header("Test-Peer", peer)
                proto?.let { header("X-Forwarded-Proto", it) }
                host?.let { header("X-Forwarded-Host", it) }
            }
            client.post("/mcp") {
                header("Test-Peer", peer)
                header(HttpHeaders.Authorization, "Bearer $GOOD_TOKEN")
                proto?.let { header("X-Forwarded-Proto", it) }
                host?.let { header("X-Forwarded-Host", it) }
                setBody("{}")
            }
            val path = if (peer in tailnetPeers) "tailnet" else "local"
            val shape = "$peer proto=$proto host=$host"
            assertEquals(200, response.status.value, shape)
            assertEquals("This is Receptor on your phone.\nTo connect an app, add this address to it:\nhttp://localhost/mcp\n", response.bodyAsText(), shape)
            assertEquals(listOf("allowedHosts", "allowedHosts", "traffic:$path"), events, shape)
        }
    }

    @Test fun `a tailnet request keeps the tailnet base and path whatever the forwarding headers say`() = testApplication {
        val events = mutableListOf<String>()
        serveToPeers(HostAllowList.build(80, "100.101.102.103", "phone.tailnet.ts.net."), events)
        val response = client.get("/") {
            header("Test-Peer", "100.64.0.9")
            header(HttpHeaders.Host, "100.101.102.103")
            header("X-Forwarded-Proto", "https")
            header("X-Forwarded-Host", "evil.example")
        }
        assertEquals(200, response.status.value)
        assertEquals("This is Receptor on your phone.\nTo connect an app, add this address to it:\nhttp://100.101.102.103/mcp\n", response.bodyAsText())
        client.post("/mcp") {
            header("Test-Peer", "100.64.0.9")
            header(HttpHeaders.Host, "100.101.102.103")
            header(HttpHeaders.Authorization, "Bearer $GOOD_TOKEN")
            header("X-Forwarded-Host", "evil.example")
            setBody("{}")
        }
        assertEquals(listOf("allowedHosts", "allowedHosts", "traffic:${TrafficPath.TAILNET.key}"), events)
    }

    @Test fun `discovery and challenges keep each private address and reject public hosts and origins`() = testApplication {
        serveToPeers(HostAllowList.build(8977, "100.101.102.103", "phone.tailnet.ts.net."), mutableListOf())
        for (peer in listOf("127.0.0.1", "100.64.0.9")) {
            fun io.ktor.client.request.HttpRequestBuilder.fromPeer(host: String) {
                header("Test-Peer", peer)
                header(HttpHeaders.Host, host)
                header("X-Forwarded-Host", "front.example")
                header("X-Forwarded-Proto", "https")
            }

            val hosts = listOf("localhost", "127.0.0.1", "100.101.102.103", "phone.tailnet.ts.net", "phone")
            for (name in hosts) {
                val host = "$name:8977"
                val base = "http://$host"
                val metadata = client.get("/.well-known/oauth-authorization-server") { fromPeer(host) }
                if (name == "phone" && peer == "127.0.0.1") {
                    assertEquals(421, metadata.status.value)
                    continue
                }
                assertEquals(200, metadata.status.value)
                val issuer = ReceptorJson.parseToJsonElement(metadata.bodyAsText()).jsonObject
                assertEquals(base, issuer["issuer"]!!.jsonPrimitive.content)
                assertEquals("$base/token", issuer["token_endpoint"]!!.jsonPrimitive.content)
                val challenge = client.post("/mcp") { fromPeer(host) }
                assertEquals(401, challenge.status.value)
                assertEquals("Bearer resource_metadata=\"$base/.well-known/oauth-protected-resource/mcp\"",
                    challenge.headers[HttpHeaders.WWWAuthenticate])
                val refused = client.post("/mcp") {
                    fromPeer(host)
                    header(HttpHeaders.Origin, "https://front.example")
                }
                assertEquals(403, refused.status.value)
            }
            assertEquals(421, client.get("/") { fromPeer("front.example") }.status.value)
        }
    }

    private companion object {
        const val GOOD_TOKEN = "good"
    }
}

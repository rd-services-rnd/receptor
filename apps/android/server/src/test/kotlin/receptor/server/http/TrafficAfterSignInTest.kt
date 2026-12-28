package receptor.server.http

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.plugins.mutableOriginConnectionPoint
import io.ktor.server.request.header
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import receptor.core.auth.AuthReply
import receptor.core.auth.Authority
import receptor.core.auth.AuthorizeReply
import receptor.core.auth.SignInSource
import receptor.core.http.HostAllowList
import receptor.core.mcp.McpServer
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolDef
import receptor.core.mcp.ToolHost
import receptor.core.mcp.ToolResult
import receptor.core.wire.ExecMode
import receptor.core.wire.TrafficPath
import kotlin.test.Test
import kotlin.test.assertEquals

class TrafficAfterSignInTest {
    private val authority = object : Authority {
        override suspend fun register(metadata: JsonObject, source: SignInSource): AuthReply = error("unused")
        override suspend fun authorize(params: Map<String, String>, clientMetadata: JsonObject?, issuer: String, resource: String, source: SignInSource): AuthorizeReply = error("unused")
        override suspend fun poll(pendingId: String, issuer: String?): AuthorizeReply = error("unused")
        override suspend fun token(form: Map<String, String>, basic: Pair<String, String>?, resource: String): AuthReply = error("unused")
        override suspend fun check(accessToken: String, resource: String): Principal? =
            if (accessToken == GOOD_TOKEN) Principal("c1", "client", "Agent", "grant", ExecMode.RECEPTOR) else null
    }
    private val mcp = McpServer(object : ToolHost {
        override fun tools(principal: Principal) = emptyList<ToolDef>()
        override suspend fun call(name: String, arguments: JsonObject, context: ToolContext) = ToolResult.text("")
    }, "test", "test", { "test" }, {})

    private fun ApplicationTestBuilder.serve(events: MutableList<String>) = application {
        intercept(ApplicationCallPipeline.Plugins) {
            call.mutableOriginConnectionPoint.remoteAddress = call.request.header(TEST_PEER)!!
        }
        receptorModule(HttpConfig(mcp, authority, recordInputFailure = {},
            allowedHosts = { HostAllowList.build(80, TAILNET_IP, null) },
            onTraffic = { events += it.key },
        ))
    }

    @Test fun `requests that don't sign in don't count as use of the path`() = testApplication {
        val events = mutableListOf<String>()
        serve(events)
        client.get("/") { header(TEST_PEER, PEER); header(HttpHeaders.Host, TAILNET_IP) }
        client.get("/.well-known/oauth-protected-resource/mcp") { header(TEST_PEER, PEER); header(HttpHeaders.Host, TAILNET_IP) }
        client.post("/mcp") { header(TEST_PEER, PEER); header(HttpHeaders.Host, TAILNET_IP); setBody("{}") }
        client.post("/mcp") { header(TEST_PEER, PEER); header(HttpHeaders.Host, TAILNET_IP); header(HttpHeaders.Authorization, "Bearer wrong"); setBody("{}") }
        assertEquals(emptyList(), events)
    }

    @Test fun `a call with an accepted token counts as use of the path it came through`() = testApplication {
        val events = mutableListOf<String>()
        serve(events)
        client.post("/mcp") { header(TEST_PEER, PEER); header(HttpHeaders.Host, TAILNET_IP); header(HttpHeaders.Authorization, "Bearer $GOOD_TOKEN"); setBody("{}") }
        client.post("/mcp") { header(TEST_PEER, "127.0.0.1"); header(HttpHeaders.Host, "127.0.0.1"); header(HttpHeaders.Authorization, "Bearer $GOOD_TOKEN"); setBody("{}") }
        assertEquals(listOf(TrafficPath.TAILNET.key, TrafficPath.LOCAL.key), events)
    }

    private companion object {
        const val TEST_PEER = "Test-Peer"
        const val PEER = "100.64.0.9"
        const val TAILNET_IP = "100.101.102.103"
        const val GOOD_TOKEN = "good"
    }
}

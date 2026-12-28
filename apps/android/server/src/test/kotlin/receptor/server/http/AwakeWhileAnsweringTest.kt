package receptor.server.http

import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.history.History
import receptor.core.history.HistoryEvent
import receptor.core.ReceptorJson
import receptor.core.gateway.GatewayInput
import receptor.core.mcp.McpServer
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolDef
import receptor.core.mcp.ToolHost
import receptor.core.mcp.ToolResult
import receptor.server.hosted.EnrolledPhone
import receptor.server.hosted.GatewayFrame
import receptor.server.hosted.GatewayLink
import receptor.server.hosted.buildTestAuthServer
import receptor.server.mcp.Busy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AwakeWhileAnsweringTest {
    private class CountingBusy : Busy {
        val begun = AtomicInteger()
        val ended = AtomicInteger()
        override fun begin() { begun.incrementAndGet() }
        override fun end() { ended.incrementAndGet() }
    }

    private val mcp = McpServer(object : ToolHost {
        override fun tools(principal: Principal) = emptyList<ToolDef>()
        override suspend fun call(name: String, arguments: JsonObject, context: ToolContext) = ToolResult.text("")
    }, "test", "test", { "test" }, {})

    @Test fun `direct requests retain no request id or caller data`() = testApplication {
        val rows = CopyOnWriteArrayList<HistoryEvent>()
        val history = History(Clock { 1 }) { rows.add(it) }
        application { receptorModule(HttpConfig(mcp, buildTestAuthServer(), {}, { testHosts() }, history = history)) }
        client.post("/mcp?name=private") {
            headers.append("X-Private", "192.0.2.1")
            setBody("private message")
        }
        val arrived = rows.filterIsInstance<HistoryEvent.RequestArrived>().single()
        assertEquals(null, arrived.requestId)
        assertEquals(HistoryEvent.Route.MCP, arrived.route)
        val report = rows.joinToString { it.toRow() }
        for (text in listOf("private", "192.0.2.1", "/mcp", "message")) assertFalse(report.contains(text, true))
    }

    @Test fun `the phone stays awake while it answers each direct request`() = testApplication {
        val busy = CountingBusy()
        application { receptorModule(HttpConfig(mcp, buildTestAuthServer(), recordInputFailure = {}, allowedHosts = { testHosts() }, busy = busy)) }
        client.get("/")
        client.post("/mcp") { setBody("{}") }
        client.get("/.well-known/oauth-protected-resource/mcp")
        assertEquals(3, busy.begun.get())
        assertEquals(3, busy.ended.get())
    }

    @Test fun `the phone stays awake from a gateway request's arrival until it is answered`() = runBlocking {
        val busy = CountingBusy()
        val scope = CoroutineScope(Dispatchers.IO)
        val config = HttpConfig(mcp, buildTestAuthServer(), recordInputFailure = {}, allowedHosts = { testHosts() }, busy = busy)
        val link = GatewayLink(config, "https://mcp.example.test", scope, {}, { error("unused") }, { error("unused") }, { error("unused") }) {}
        val frames = Channel<GatewayFrame>(Channel.UNLIMITED)
        val request = GatewayInput.parse(ReceptorJson.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("t", "req"); put("id", "1".padStart(32, '0')); put("method", "GET"); put("path", "/nowhere")
            put("headers", buildJsonObject {}); put("body", "")
        }), {}) as GatewayInput.Request
        link.start(request, EnrolledPhone.parse("0123456789ab", {}), frames::send)
        assertEquals(1, busy.begun.get())
        withTimeout(10_000) { while (busy.ended.get() == 0) delay(10) }
        assertEquals(1, busy.ended.get())
    }
}

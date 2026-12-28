package receptor.server.hosted

import receptor.core.Clock
import receptor.core.history.History
import receptor.core.history.HistoryEvent
import receptor.core.gateway.HostedEnrolment
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest
import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class GatewayLinkFailureTest {
    private val home: File = Files.createTempDirectory("receptor-gateway-failure").toFile()
    private val auth = buildTestAuthServer()
    private val uncaught = Collections.synchronizedList(mutableListOf<Throwable>())
    private val events = CopyOnWriteArrayList<HistoryEvent>()
    private val failures = Collections.synchronizedList(mutableListOf<String>())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> uncaught += e })
    private val toPhone = Channel<String>(Channel.UNLIMITED)
    private val fromPhone = Channel<JsonObject>(Channel.UNLIMITED)
    private var onActivityRead: suspend (ActivityPageRequest) -> ActivityPage = { ActivityPage(emptyList(), more = false) }
    private var onAudit: suspend () -> Unit = {}

    @AfterTest fun clean() {
        scope.cancel()
        home.deleteRecursively()
    }

    private fun gateway(block: suspend () -> Unit) = testApplication {
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                launch { for (text in toPhone) send(Frame.Text(text)) }
                for (frame in incoming) if (frame is Frame.Text) fromPhone.send(ReceptorJson.parseToJsonElement(frame.readText()).jsonObject)
            }
        }
        val enrolment = HostedEnrolment("http://localhost", "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
        val gatewayLink = buildTestGatewayLink(
            home = home,
            history = History(Clock { 1 }) { events.add(it) },
            scope = scope,
            auth = auth,
            recordFailure = failures::add,
            readActivityPage = { onActivityRead(it) },
            audit = { _, _, _, _ -> onAudit() },
        )
        val link = HostedLink(
            "http://localhost",
            HostedEnrolPass.SignIn(grantedSignInForTest),
            MemoryHostedStore(enrolment),
            gatewayLink,
            scope,
            recordFailure = failures::add,
            client = createClient { install(ClientWebSockets) },
        )
        link.start()
        try { block() } finally { link.stop() }
    }

    private fun id(n: Int) = n.toString().padStart(32, '0')

    private fun frame(id: String, method: String, path: String, headers: Map<String, String> = emptyMap(), body: String = ""): String =
        ReceptorJson.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("t", "req")
            put("id", id)
            put("method", method)
            put("path", path)
            put("headers", JsonObject(headers.mapValues { JsonPrimitive(it.value) }))
            put("body", body)
        })

    private class Reply(val status: Int, val body: String, val isFailed: Boolean)

    private suspend fun awaitReply(id: String): Reply = withTimeout(5_000) {
        val head = fromPhone.receive()
        assertEquals(id, head.text("id"))
        assertEquals("head", head.text("t"))
        val chunks = StringBuilder()
        var isFailed = false
        while (true) {
            val next = fromPhone.receive()
            assertEquals(id, next.text("id"))
            if (next.text("t") == "end") {
                isFailed = next["failed"]?.jsonPrimitive?.boolean == true
                break
            }
            assertEquals("chunk", next.text("t"))
            chunks.append(next.text("data")!!)
        }
        Reply(head["status"]!!.jsonPrimitive.int, chunks.toString(), isFailed)
    }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.content

    @Test fun `a request whose handling throws an Error gets a 500 failure reply and logs one event`() = gateway {
        onActivityRead = { throw ExceptionInInitializerError(IllegalStateException("pattern failed")) }
        toPhone.send(frame(id(1), "GET", "/activity"))
        val reply = awaitReply(id(1))
        assertEquals(500, reply.status)
        assertEquals(id(1), events.filterIsInstance<HistoryEvent.RequestArrived>().single().requestId)
        withTimeout(5_000) { while (events.none { it is HistoryEvent.ReplyEnded }) delay(10) }
        assertEquals(HistoryEvent.Outcome.FAILED, events.filterIsInstance<HistoryEvent.ReplyEnded>().single().outcome)
        assertFalse(events.joinToString { it.toRow() }.contains("/activity"))
        assertEquals("Receptor couldn't answer this request", reply.body)
        assertFalse(reply.isFailed)
        assertEquals(listOf("Gateway request failed"), failures.toList())
        assertEquals(emptyList(), uncaught.toList())

        toPhone.send(frame(id(2), "GET", "/unknown"))
        assertEquals(404, awaitReply(id(2)).status)
    }

    @Test fun `a streamed request whose handling throws an Error after head ends with a failed end frame`() = gateway {
        val token = signInForTest(auth, "https://mcp.example.test/mcp")
        onAudit = { throw AssertionError("stream failed") }
        val rpc = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"exec","arguments":{"cmd":"echo hi","timeout_s":30},"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""
        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "MCP-Protocol-Version" to "2026-07-28",
            "Mcp-Method" to "tools/call",
            "Mcp-Name" to "exec",
            "Accept" to "application/json, text/event-stream",
            "Content-Type" to "application/json",
        )
        toPhone.send(frame(id(3), "POST", "/mcp", headers, rpc))
        val reply = awaitReply(id(3))
        assertEquals(200, reply.status)
        assertTrue(reply.isFailed)
        assertEquals(listOf("Gateway request failed"), failures.toList())
        assertEquals(emptyList(), uncaught.toList())
    }

    @Test fun `a completed activity read records timings without any response content`() = gateway {
        onActivityRead = { ActivityPage(emptyList(), more = false) }
        toPhone.send(frame(id(6), "GET", "/activity"))
        assertEquals(200, awaitReply(id(6)).status)
        withTimeout(5_000) { while (events.none { it is HistoryEvent.ReplyEnded }) delay(10) }
        assertEquals(id(6), events.filterIsInstance<HistoryEvent.ReplyStarted>().single().requestId)
        assertEquals(HistoryEvent.Outcome.OK, events.filterIsInstance<HistoryEvent.ReplyEnded>().single().outcome)
    }

    @Test fun `a cancelled request sends no failure reply and logs no failure event`() = gateway {
        val started = CompletableDeferred<Unit>()
        onActivityRead = {
            started.complete(Unit)
            CompletableDeferred<ActivityPage>().await()
        }
        toPhone.send(frame(id(4), "GET", "/activity"))
        withTimeout(5_000) { started.await() }
        toPhone.send("""{"t":"cancel","id":"${id(4)}"}""")
        assertNull(withTimeoutOrNull(1_000) { fromPhone.receive() })
        assertEquals(id(4), events.filterIsInstance<HistoryEvent.RequestCancelled>().single().requestId)
        assertEquals(emptyList(), failures.toList())
        assertEquals(emptyList(), uncaught.toList())
    }

    @Test fun `a dropped socket ends outstanding requests as unreachable`() {
        gateway {
            val started = CompletableDeferred<Unit>()
            onActivityRead = {
                started.complete(Unit)
                CompletableDeferred<ActivityPage>().await()
            }
            toPhone.send(frame(id(5), "GET", "/activity"))
            withTimeout(5_000) { started.await() }
        }
        runBlocking {
            withTimeout(5_000) {
                while (events.none { it is HistoryEvent.ReplyEnded }) delay(10)
            }
        }
        val ended = events.filterIsInstance<HistoryEvent.ReplyEnded>().single()
        assertEquals(id(5), ended.requestId)
        assertEquals(HistoryEvent.Outcome.UNREACHABLE, ended.outcome)
    }

    @Test fun `requests detach before waiting for a socket close reason`() = runBlocking {
        val order = mutableListOf<String>()
        receiveUntilClosed({ order += "frames ended" }, { order += "detached" }, {
            assertEquals(listOf("frames ended", "detached"), order)
        })
    }
}

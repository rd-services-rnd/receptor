package receptor.server.hosted

import receptor.core.gateway.HostedEnrolment
import io.ktor.client.HttpClient
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.auth.AuthServer
import receptor.core.connection.ConnectionHealthPage
import receptor.core.gateway.GatewayBinaryFrame
import receptor.server.files.FileLinks
import java.io.File
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

internal class GatewayRelayHarness(
    private val home: File,
    private val files: FileLinks?,
    private val auth: AuthServer = buildTestAuthServer(),
    private val readConnectionHealth: suspend () -> ConnectionHealthPage = { ConnectionHealthPage(emptyList()) },
) {
    class Reply(val status: Int, val headers: JsonObject, val chunkCount: Int, val bytes: ByteArray, val isFailed: Boolean = false) {
        val text: String get() = bytes.toString(Charsets.UTF_8)
    }

    sealed interface FromPhone {
        class Json(val frame: JsonObject) : FromPhone

        class Binary(val frame: GatewayBinaryFrame) : FromPhone
    }

    private val scope = CoroutineScope(Dispatchers.IO)
    private val toPhone = Channel<Frame>(Channel.UNLIMITED)
    private val fromPhone = Channel<FromPhone>(Channel.UNLIMITED)
    private var nextId = 1

    fun run(block: suspend GatewayRelayHarness.() -> Unit) = runWithPhone({ client -> startLink(client)::stop }, block)

    fun runWithPhone(start: (HttpClient) -> () -> Unit, block: suspend GatewayRelayHarness.() -> Unit) = testApplication {
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                launch { for (frame in toPhone) send(frame) }
                for (frame in incoming) when (frame) {
                    is Frame.Text -> fromPhone.send(FromPhone.Json(ReceptorJson.parseToJsonElement(frame.readText()).jsonObject))
                    is Frame.Binary -> fromPhone.send(FromPhone.Binary(checkNotNull(GatewayBinaryFrame.parse(frame.readBytes()))))
                    else -> Unit
                }
            }
        }
        val stop = start(createClient { install(ClientWebSockets) })
        try { block() } finally { stop() }
    }

    private fun startLink(client: HttpClient): HostedLink {
        val enrolment = HostedEnrolment("http://localhost", "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
        val link = HostedLink("http://localhost", HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(enrolment), buildTestGatewayLink(home, scope, auth = auth, files = files, readConnectionHealth = readConnectionHealth), scope, recordFailure = {}, client = client)
        link.start()
        return link
    }

    suspend fun sendText(frame: String) = toPhone.send(Frame.Text(frame))

    suspend fun get(path: String, headers: Map<String, String> = emptyMap()): Reply = exchange("GET", path, headers, null)

    suspend fun send(method: String, path: String, headers: Map<String, String>, body: ByteArray): Reply = exchange(method, path, headers, body)

    suspend fun startRequest(method: String, path: String): String {
        val id = nextRequestId()
        sendRequest(id, method, path, emptyMap(), null)
        return id
    }

    fun newRequestId(): String = nextRequestId()

    suspend fun announceBody(id: String, method: String, path: String, bodyBytes: Int) {
        val frame = ReceptorJson.parseToJsonElement(buildRequestFrame(id, method, path, emptyMap(), ByteArray(bodyBytes) { 1 })).jsonObject
        toPhone.send(Frame.Text(ReceptorJson.encodeToString(JsonObject.serializer(), frame)))
    }

    suspend fun sendBodyFrame(id: String, bytes: ByteArray) =
        toPhone.send(Frame.Binary(true, GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REQUEST_BODY, id, bytes)))

    suspend fun hearsNothing(): Boolean = withTimeoutOrNull(600) { fromPhone.receive() } == null

    suspend fun cancel(id: String) = toPhone.send(Frame.Text("""{"t":"cancel","id":"$id"}"""))

    private suspend fun exchange(method: String, path: String, headers: Map<String, String>, body: ByteArray?): Reply {
        val id = nextRequestId()
        sendRequest(id, method, path, headers, body)
        return readReply()
    }

    suspend fun sendCredit(id: String, bytes: Long) = toPhone.send(Frame.Text("""{"t":"credit","id":"$id","bytes":$bytes}"""))

    suspend fun drainBinary(): ByteArray {
        val body = java.io.ByteArrayOutputStream()
        while (true) {
            val next = withTimeoutOrNull(600) { fromPhone.receive() } ?: return body.toByteArray()
            body.write((next as FromPhone.Binary).frame.payload)
        }
    }

    suspend fun readReply(grantsCredit: Boolean = true): Reply = withTimeout(30_000) { readBody(readHead(), grantsCredit) }

    suspend fun readJson(): JsonObject = (fromPhone.receive() as FromPhone.Json).frame

    suspend fun readHead(): JsonObject {
        val head = readJson()
        check(head.text("t") == "head") { "expected a head, got $head" }
        return head
    }

    suspend fun readBody(head: JsonObject, grantsCredit: Boolean = true): Reply {
        val id = head.text("id")
        val body = java.io.ByteArrayOutputStream()
        var chunks = 0
        var isFailed = false
        while (true) {
            when (val next = fromPhone.receive()) {
                is FromPhone.Binary -> {
                    check(next.frame.kind == GatewayBinaryFrame.Kind.REPLY_BODY) { "expected a reply body, got ${next.frame.kind}" }
                    chunks++
                    body.write(next.frame.payload)
                    if (grantsCredit) sendCredit(id, next.frame.payload.size.toLong())
                }
                is FromPhone.Json -> {
                    if (next.frame.text("t") == "end") {
                        isFailed = next.frame["failed"]?.jsonPrimitive?.boolean == true
                        break
                    }
                    check(next.frame.text("t") == "chunk") { "expected a chunk or an end, got ${next.frame}" }
                    chunks++
                    val data = next.frame.text("data").toByteArray()
                    body.write(data)
                    if (grantsCredit) sendCredit(id, data.size.toLong())
                }
            }
        }
        return Reply(head.getValue("status").jsonPrimitive.int, head.getValue("headers").jsonObject, chunks, body.toByteArray(), isFailed)
    }

    private fun nextRequestId() = (nextId++).toString().padStart(32, '0')

    private suspend fun sendRequest(id: String, method: String, path: String, headers: Map<String, String>, body: ByteArray?) {
        toPhone.send(Frame.Text(buildRequestFrame(id, method, path, headers, body)))
        if (body != null && body.isNotEmpty()) toPhone.send(Frame.Binary(true, GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REQUEST_BODY, id, body)))
    }

    private fun buildRequestFrame(id: String, method: String, path: String, headers: Map<String, String>, body: ByteArray?): String =
        ReceptorJson.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("t", "req"); put("id", id); put("method", method); put("path", path)
            put("headers", JsonObject(headers.mapValues { JsonPrimitive(it.value) }))
            put("body", "")
            if (body != null && body.isNotEmpty()) put("bodyBytes", body.size)
        })

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
}

internal fun JsonObject.header(name: String): String? = this[name]?.jsonPrimitive?.content

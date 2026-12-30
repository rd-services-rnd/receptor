package receptor.server.hosted

import receptor.server.TemporaryHomes
import receptor.core.gateway.HostedEnrolment
import receptor.shell.FrontHomes
import receptor.shell.Shell
import receptor.shell.ShellConfig
import receptor.core.testIds
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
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
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest
import receptor.core.connection.ConnectionHealthPage
import receptor.core.remote.NarrowResult
import receptor.core.wire.BrokerRequest
import receptor.core.audit.SyncedEntry
import receptor.core.auth.AuthServer
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.PendingAuthorization
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayUsageLimit
import receptor.core.mcp.McpServer
import receptor.server.broker.BrokerCalls
import receptor.server.files.JvmImageCodec
import receptor.server.http.HttpConfig
import receptor.server.http.heldPairingWindow
import receptor.server.http.testHosts
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.RecordingCallGrants
import receptor.server.mcp.ReceptorProcessRunner
import receptor.server.mcp.ShellSandboxes
import receptor.server.mcp.ToolDefs
import java.io.File
import kotlin.test.assertEquals
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.websocket.WebSockets as ServerWebSockets

abstract class GatewayLinkFixture : TemporaryHomes() {
    protected val gatewayBase = "https://mcp.example.test"
    protected val relay = "http://localhost"
    protected val enrolment = HostedEnrolment(relay, "0123456789ab", "a".repeat(64), "0123456789ab.example.test")
    protected val home: File = createTestFolder("receptor-gateway")
    protected val pendings = mutableListOf<PendingAuthorization>()
    protected val actions = mutableListOf<String>()
    protected val auth = AuthServer(MemoryOAuthStore(), log = { action, _, _ -> actions += action.key }, onPending = { pendings += it }, gate = { null }, recordInputFailure = {}, clock = receptor.core.Clock(System::currentTimeMillis), ids = testIds(), pairing = heldPairingWindow(), findExecMode = { receptor.core.wire.ExecMode.SHELL })
    protected val scope = CoroutineScope(Dispatchers.IO)
    protected val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/local/bin:/usr/bin:/bin"), ids = testIds()) {}
    protected val mcp = McpServer(
        ReceptorTools(ReceptorProcessRunner(), audit = { _, _, _, _ -> }, grants = RecordingCallGrants(), scope = scope, images = JvmImageCodec, frontHomes = FrontHomes(home), sandboxes = ShellSandboxes(shell, home, File(home, "tmp")), recordInputFailure = {}, ids = testIds()),
        "receptor", "test", ToolDefs::instructions, {},
    )
    protected var deviceSetBroker: BrokerCalls? = null
    protected var advertisedApproval: String? = null
    protected var advertisedSupport: String? = null
    protected val toPhone = Channel<String>(Channel.UNLIMITED)
    protected val fromPhone = Channel<JsonObject>(Channel.UNLIMITED)
    protected val held = mutableListOf<JsonObject>()
    protected val usageLimits = Channel<GatewayUsageLimit>(Channel.UNLIMITED)
    protected val linkCodeBearers = mutableListOf<String?>()
    protected lateinit var link: HostedLink
    protected val activityReads = mutableListOf<ActivityPageRequest>()
    protected val activityPage = ActivityPage(listOf(SyncedEntry.ActionAndTime(9, 9_000, "unlock.failed"), SyncedEntry.WithConnection(8, 8_000, "sms.send", "conn-1")), more = true)

    protected fun readActivityPage(request: ActivityPageRequest): ActivityPage {
        activityReads += request
        return activityPage
    }

    protected val narrowings = mutableListOf<BrokerRequest.Narrow>()

    protected val signingPair = receptor.core.remote.P256TestSigner.newKeyPair()

    protected fun applyNarrowing(request: BrokerRequest.Narrow): NarrowResult {
        narrowings += request
        if (request.signed.narrowing is receptor.core.remote.RemoteNarrowing.SignOut) {
            val key = receptor.core.remote.RelayNarrowKey.parse(receptor.core.remote.P256TestSigner.toBuiltInText(signingPair))
            val verdict = receptor.core.remote.RemoteNarrowingCheck.check(request.signed, request.phoneId, key, receptor.core.remote.StoredRemoteSeq.NoneApplied)
            if (verdict !is receptor.core.remote.RemoteNarrowingCheck.Verdict.Apply) return NarrowResult.REFUSED
            auth.signOut(verdict.narrowing.toRefText())
        }
        return NarrowResult.APPLIED
    }

    protected fun gateway(
        config: HttpConfig = HttpConfig(mcp, auth, recordInputFailure = {}, allowedHosts = { testHosts() }, deviceSetBroker = deviceSetBroker),
        routes: Route.() -> Unit = {},
        block: suspend ApplicationTestBuilder.() -> Unit,
    ) = testApplication {
        application { install(ServerWebSockets) }
        routing {
            webSocket("/v1/phone") {
                advertisedApproval = call.request.headers["x-receptor-approval"]
                advertisedSupport = call.request.headers["x-receptor-device-sets"]
                launch { for (text in toPhone) send(Frame.Text(text)) }
                for (frame in incoming) if (frame is Frame.Text) fromPhone.send(ReceptorJson.parseToJsonElement(frame.readText()).jsonObject)
            }
            post(GatewayLinkCode.PATH) {
                linkCodeBearers += call.request.headers[HttpHeaders.Authorization]
                call.respondText("""{"code":"ABCD-EFGH-JKMN","expiresInSeconds":600}""", ContentType.Application.Json)
            }
            routes()
        }
        link = HostedLink(
            relay, HostedEnrolPass.SignIn(grantedSignInForTest), MemoryHostedStore(enrolment),
            GatewayLink(config, gatewayBase, scope, usageLimits::send, ::readActivityPage, { ConnectionHealthPage(emptyList()) }, ::applyNarrowing) {},
            scope, recordFailure = {}, client = createClient { install(ClientWebSockets) },
        )
        link.start()
        try { block() } finally { link.stop() }
    }

    protected suspend fun signIn(resource: String = "$gatewayBase/mcp"): String = signInForTest(auth, resource)

    protected fun request(id: String, token: String?, method: String, params: String = "", name: String? = null, sse: Boolean = false, body: String? = null): String {
        val headers = buildJsonObject {
            token?.let { put("Authorization", "Bearer $it") }
            put("MCP-Protocol-Version", "2026-07-28")
            put("Mcp-Method", method)
            name?.let { put("Mcp-Name", it) }
            put("Accept", if (sse) "application/json, text/event-stream" else "application/json")
            put("Content-Type", "application/json")
        }
        val rpc = body ?: """{"jsonrpc":"2.0","id":1,"method":"$method","params":{$params${if (params.isEmpty()) "" else ","}"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""
        return ReceptorJson.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("t", "req"); put("id", id); put("method", "POST"); put("path", "/mcp"); put("headers", headers); put("body", rpc)
        })
    }

    protected fun frame(id: String, method: String, path: String, headers: Map<String, String> = emptyMap(), body: String = ""): String =
        ReceptorJson.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("t", "req"); put("id", id); put("method", method); put("path", path)
            put("headers", JsonObject(headers.mapValues { JsonPrimitive(it.value) })); put("body", body)
        })

    protected fun execParams(cmd: String) =
        """"name":"exec","arguments":{"cmd":${ReceptorJson.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(cmd))},"timeout_s":30}"""

    protected class Reply(val status: Int, val headers: JsonObject, val chunks: List<String>, val end: JsonObject) {
        val body get() = chunks.joinToString("")
    }

    protected suspend fun nextFrameFor(id: String, timeoutMs: Long): JsonObject? {
        held.firstOrNull { it.text("id") == id }?.let { held.remove(it); return it }
        return withTimeoutOrNull(timeoutMs) {
            var frame = fromPhone.receive()
            while (frame.text("id") != id) {
                held += frame
                frame = fromPhone.receive()
            }
            frame
        }
    }

    protected suspend fun awaitReply(id: String): Reply = withTimeout(20_000) {
        val head = nextFrameFor(id, 20_000)!!
        assertEquals("head", head.text("t"))
        val chunks = mutableListOf<String>()
        var frame: JsonObject
        while (true) {
            frame = nextFrameFor(id, 20_000)!!
            if (frame.text("t") == "end") break
            assertEquals("chunk", frame.text("t"))
            chunks += frame.text("data")!!
        }
        Reply(head["status"]!!.jsonPrimitive.int, head["headers"]!!.jsonObject, chunks, frame)
    }

    protected fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.content

    protected fun id(n: Int) = n.toString().padStart(32, '0')
}

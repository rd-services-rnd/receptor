package receptor.server.http

import receptor.server.TemporaryHomes
import receptor.shell.FrontHomes
import receptor.shell.Shell
import receptor.shell.ShellConfig
import receptor.core.testIds
import receptor.core.wire.ExecMode
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.auth.AuthServer
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.PairingWindow
import receptor.core.auth.PendingAuthorization
import receptor.core.mcp.McpServer
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName
import receptor.core.policy.RuntimeTaint
import receptor.core.policy.Sessions
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeInstance
import receptor.server.files.JvmImageCodec
import receptor.server.mcp.FakeReceptor
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.RecordingCallGrants
import receptor.server.mcp.ReceptorProcessRunner
import receptor.server.mcp.ShellSandboxes
import receptor.server.mcp.ToolDefs
import java.io.File

abstract class EndToEndFixture : TemporaryHomes() {
    protected val inputFailures = mutableListOf<String>()
    protected val home: File = createTestFolder("receptor-home")
    protected val pendings = mutableListOf<PendingAuthorization>()
    protected var isOpen = true
    protected var pairingNow = 0L
    protected val pairing = PairingWindow(receptor.core.Clock { pairingNow }).apply { hold() }
    protected var callerExecMode = ExecMode.SHELL
    protected val auth = AuthServer(
        MemoryOAuthStore(), onPending = { pendings += it }, gate = { if (isOpen) null else "Paused" }, recordInputFailure = inputFailures::add,
        clock = receptor.core.Clock(System::currentTimeMillis), ids = testIds(), pairing = pairing, findExecMode = { callerExecMode },
    )
    protected val audit = mutableListOf<String>()
    protected val sessions = Sessions(receptor.core.Clock { 0 })
    protected val front = PeerInstance(Peer(PeerApp.Front, 10_100), RuntimeInstance.parse("first1"))
    protected val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/local/bin:/usr/bin:/bin"), ids = testIds()) {}
    protected val jobScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
    protected val sandboxes = ShellSandboxes(shell, home, File(home, "tmp"))
    protected val mcp = McpServer(
        ReceptorTools(ReceptorProcessRunner(), audit = { p, t, d, o -> audit += "${p.connectionId} ${t.key} $d $o" }, grants = RecordingCallGrants(), scope = jobScope, images = JvmImageCodec, frontHomes = FrontHomes(home), sandboxes = sandboxes, recordInputFailure = inputFailures::add, ids = testIds()),
        "receptor", "test", ToolDefs::instructions, inputFailures::add,
    )

    protected val receptorOnlyMcp = McpServer(
        ReceptorTools(
            ReceptorProcessRunner(FakeReceptor.write(createTestFolder("receptor-lib"))),
            audit = ::recordRuntimeReport, grants = RecordingCallGrants(), images = JvmImageCodec, frontHomes = FrontHomes(home),
            sandboxes = sandboxes, recordInputFailure = inputFailures::add, ids = testIds(),
        ),
        "receptor", "test", ToolDefs::instructions, inputFailures::add,
    )

    protected fun app(mcp: McpServer = this.mcp, block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { receptorModule(HttpConfig(mcp, auth, recordInputFailure = {}, allowedHosts = { testHosts() }, keepAliveMs = 200)) }
        block()
    }

    protected fun recordRuntimeReport(principal: Principal, tool: ToolName, detail: String, outcome: String) {
        RuntimeTaint.markFromReport(sessions, principal.connectionId, tool, detail, outcome, front, inputFailures::add)
        audit += "${principal.connectionId} ${tool.key} $detail $outcome"
    }

    protected suspend fun ApplicationTestBuilder.signIn() = signInAndApprove(auth, pendings)

    protected suspend fun HttpClient.mcp(token: String, method: String, params: String = "", name: String? = null, sse: Boolean = false): HttpResponse =
        post("/mcp") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("MCP-Protocol-Version", "2026-07-28")
            header("Mcp-Method", method)
            name?.let { header("Mcp-Name", it) }
            header(HttpHeaders.Accept, if (sse) "application/json, text/event-stream" else "application/json")
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":1,"method":"$method","params":{$params${if (params.isEmpty()) "" else ","}"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}""")
        }

    protected suspend fun HttpClient.exec(token: String, cmd: String, timeout: Int = 30): JsonObject {
        val esc = ReceptorJson.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(cmd))
        val r = mcp(token, "tools/call", """"name":"exec","arguments":{"cmd":$esc,"timeout_s":$timeout}""", "exec")
        return json(r.bodyAsText())["result"]!!.jsonObject
    }

    protected suspend fun HttpClient.view(token: String, path: String): JsonObject {
        val encoded = JsonPrimitive(path).toString()
        val response = mcp(token, "tools/call", """"name":"view","arguments":{"path":$encoded}""", "view")
        return json(response.bodyAsText()).getValue("result").jsonObject
    }
}

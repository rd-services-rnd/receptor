package receptor.server.http

import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.jsonPrimitive
import receptor.server.TemporaryHomes
import receptor.core.Clock
import receptor.core.audit.AgentCalls
import receptor.core.audit.ExecAuditDetail
import receptor.core.auth.AuthServer
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.PairingWindow
import receptor.core.auth.PendingAuthorization
import receptor.core.connection.ConnectionHealth
import receptor.core.connection.HomeLine
import receptor.core.connection.SignInHealth
import receptor.core.connection.SignInState
import receptor.core.connection.findLastUsedAt
import receptor.core.mcp.McpServer
import receptor.core.mcp.ToolName
import receptor.core.sha256B64Url
import receptor.core.testIds
import receptor.core.wire.ExecMode
import receptor.shell.FrontHomes
import receptor.shell.Shell
import receptor.shell.ShellConfig
import receptor.server.files.JvmImageCodec
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.RecordingCallGrants
import receptor.server.mcp.ReceptorProcessRunner
import receptor.server.mcp.ShellSandboxes
import receptor.server.mcp.ToolDefs
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LastUsedEndToEndTest : TemporaryHomes() {
    @Test fun refreshAndToolsListDoNotStampLastUsedWhileExecAndViewDo() = testApplication {
        var now = 1_000_000L
        val clock = Clock { now }
        val home = createTestFolder("receptor-last-used")
        File(home, "note.txt").writeText("hello")
        val pendings = mutableListOf<PendingAuthorization>()
        val pairing = PairingWindow(clock).apply { hold() }
        val store = MemoryOAuthStore()
        val auth = AuthServer(
            store,
            clock = clock,
            onPending = { pendings += it },
            gate = { null },
            recordInputFailure = {},
            ids = testIds(),
            pairing = pairing,
            findExecMode = { ExecMode.SHELL },
        )
        val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/local/bin:/usr/bin:/bin"), ids = testIds()) {}
        val sandboxes = ShellSandboxes(shell, home, File(home, "tmp"))
        val mcp = McpServer(
            ReceptorTools(
                ReceptorProcessRunner(),
                audit = { principal, tool, _, outcome ->
                    if (AgentCalls.isRecordedCall(tool, outcome)) auth.recordCallUse(principal.connectionId)
                },
                grants = RecordingCallGrants(),
                images = JvmImageCodec,
                frontHomes = FrontHomes(home),
                sandboxes = sandboxes,
                recordInputFailure = {},
                ids = testIds(),
            ),
            "receptor",
            "test",
            ToolDefs::instructions,
            {},
        )
        application { receptorModule(HttpConfig(mcp, auth, recordInputFailure = {}, allowedHosts = { testHosts() }, keepAliveMs = 200)) }

        fun healthLastGoodCallMs(): Long? = ConnectionHealth.build(
            ConnectionHealth.Facts(auth.connections().single(), null, false, SignInHealth(SignInState.VALID, null, null, null)),
            callsToday = 0,
        ).lastGoodCallMs

        val noFollow = createClient { followRedirects = false }
        val reg = json(noFollow.post("/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"client_name":"Claude","redirect_uris":["http://localhost:5555/callback"]}""")
        }.bodyAsText())
        val clientId = reg["client_id"]!!.jsonPrimitive.content
        val verifier = "v".repeat(64)
        noFollow.get(
            "/authorize?response_type=code&client_id=$clientId&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcallback" +
                "&code_challenge=${sha256B64Url(verifier)}&code_challenge_method=S256&state=s1&resource=http%3A%2F%2Flocalhost%2Fmcp",
        )
        val pending = pendings.last()
        auth.decide(pending.id, true)
        assertNull(auth.connections().single().signedInAt)
        val location = noFollow.get("/authorize/wait?id=${pending.id}").headers[HttpHeaders.Location]!!
        val code = Regex("code=([^&]+)").find(location)!!.groupValues[1]

        now += 5_000L
        val signedInAt = now
        val firstTokens = json(noFollow.submitForm("/token", parameters {
            append("grant_type", "authorization_code")
            append("code", code)
            append("client_id", clientId)
            append("redirect_uri", "http://localhost:5555/callback")
            append("code_verifier", verifier)
        }).bodyAsText())
        assertEquals(signedInAt, auth.connections().single().signedInAt)
        assertNull(auth.connections().single().findLastUsedAt())
        assertNull(healthLastGoodCallMs())
        val expiredWithoutToolCalls = SignInHealth.build(
            auth.connections().single(),
            isSignedIn = false,
            refreshExpiresMs = null,
            nowMs = signedInAt + AuthServer.REFRESH_TTL_MS + 1,
        )
        assertEquals(receptor.core.connection.PhoneRefusal.SIGNED_OUT_IDLE, expiredWithoutToolCalls.reason)

        now += 10 * 60_000L
        val refreshed = json(noFollow.submitForm("/token", parameters {
            append("grant_type", "refresh_token")
            append("refresh_token", firstTokens["refresh_token"]!!.jsonPrimitive.content)
            append("client_id", clientId)
        }).bodyAsText())
        assertEquals(signedInAt, auth.connections().single().signedInAt)
        var accessToken = refreshed["access_token"]!!.jsonPrimitive.content
        val nextRefresh = refreshed["refresh_token"]!!.jsonPrimitive.content
        assertNull(auth.connections().single().findLastUsedAt())
        assertNull(healthLastGoodCallMs())

        now += 10 * 60_000L
        for (method in listOf("initialize", "tools/list")) {
            val reply = client.post("/mcp") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                header("MCP-Protocol-Version", "2026-07-28")
                header("Mcp-Method", method)
                header(HttpHeaders.Accept, "application/json")
                contentType(ContentType.Application.Json)
                setBody("""{"jsonrpc":"2.0","id":1,"method":"$method","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}""")
            }
            assertEquals(200, reply.status.value)
        }
        assertNull(auth.connections().single().findLastUsedAt())
        assertEquals(HomeLine.Unused(1), HomeLine.build(auth.connections(), pausedIds = emptySet(), signedOutIds = emptySet()))
        assertNull(healthLastGoodCallMs())

        now += 5 * 60_000L
        val execAt = now
        val execReply = client.post("/mcp") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            header("MCP-Protocol-Version", "2026-07-28")
            header("Mcp-Method", "tools/call")
            header("Mcp-Name", "exec")
            header(HttpHeaders.Accept, "application/json")
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"exec","arguments":{"cmd":"echo hi","timeout_s":10},"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}""")
        }
        assertEquals(200, execReply.status.value)
        assertEquals(execAt, auth.connections().single().findLastUsedAt())
        assertEquals(HomeLine.Used(1, execAt), HomeLine.build(auth.connections(), pausedIds = emptySet(), signedOutIds = emptySet()))
        assertEquals(execAt, healthLastGoodCallMs())

        now += 20 * 60_000L
        val secondRefresh = json(noFollow.submitForm("/token", parameters {
            append("grant_type", "refresh_token")
            append("refresh_token", nextRefresh)
            append("client_id", clientId)
        }).bodyAsText())
        accessToken = secondRefresh["access_token"]!!.jsonPrimitive.content
        val listAfterExec = client.post("/mcp") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            header("MCP-Protocol-Version", "2026-07-28")
            header("Mcp-Method", "tools/list")
            header(HttpHeaders.Accept, "application/json")
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":3,"method":"tools/list","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}""")
        }
        assertEquals(200, listAfterExec.status.value)
        assertEquals(execAt, auth.connections().single().findLastUsedAt())
        assertEquals(execAt, healthLastGoodCallMs())

        now += 15 * 60_000L
        val viewAt = now
        val viewReply = client.post("/mcp") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            header("MCP-Protocol-Version", "2026-07-28")
            header("Mcp-Method", "tools/call")
            header("Mcp-Name", "view")
            header(HttpHeaders.Accept, "application/json")
            contentType(ContentType.Application.Json)
            setBody("""{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"view","arguments":{"path":"note.txt"},"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}""")
        }
        assertEquals(200, viewReply.status.value)
        assertEquals(viewAt, auth.connections().single().findLastUsedAt())
        assertEquals(viewAt, healthLastGoodCallMs())
    }

    @Test fun agentCallsCountsOnlyNonRefusedToolStartsAsCallUse() {
        assertTrue(AgentCalls.isRecordedCall(ToolName.EXEC, ExecAuditDetail.STARTED))
        assertTrue(AgentCalls.isRecordedCall(ToolName.EXEC, ExecAuditDetail.JOB_STARTING))
        assertTrue(AgentCalls.isRecordedCall(ToolName.VIEW, "ok"))
        assertFalse(AgentCalls.isRecordedCall(ToolName.EXEC, ExecAuditDetail.buildExitOutcome(0)))
        assertFalse(AgentCalls.isRecordedCall(ToolName.EXEC, ExecAuditDetail.JOB_ENDED))
        assertFalse(AgentCalls.isRecordedCall(ToolName.EXEC, ExecAuditDetail.buildRefusedOutcome("paused")))
        assertFalse(AgentCalls.isRecordedCall(ToolName.VIEW, ExecAuditDetail.buildRefusedOutcome("paused")))
        assertFalse(AgentCalls.isRecordedCall(null, "ok"))
    }
}

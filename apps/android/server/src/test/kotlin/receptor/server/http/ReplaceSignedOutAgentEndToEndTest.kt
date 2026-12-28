package receptor.server.http

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.jsonPrimitive
import receptor.server.TemporaryHomes
import receptor.core.Clock
import receptor.core.auth.AuthServer
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.PairingWindow
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInTarget
import receptor.core.mcp.McpServer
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
import kotlin.test.assertTrue

class ReplaceSignedOutAgentEndToEndTest : TemporaryHomes() {
    private var now = 1_000_000L
    private val clock = Clock { now }
    private val pendings = mutableListOf<PendingAuthorization>()
    private val callers = mutableListOf<String>()
    private val auth = AuthServer(
        MemoryOAuthStore(), clock = clock, onPending = { pendings += it }, gate = { null }, recordInputFailure = {},
        ids = testIds(), pairing = PairingWindow(clock).apply { hold() }, findExecMode = { ExecMode.SHELL },
    )
    private val verifier = "v".repeat(64)

    private class SignedIn(val clientId: String, val access: String, val refresh: String)

    @Test fun anAppSigningInAgainCanReplaceItsSignedOutAgentAndKeepsUsingItsId() = testApplication {
        application { receptorModule(HttpConfig(buildMcp(), auth, recordInputFailure = {}, allowedHosts = { testHosts() }, keepAliveMs = 200)) }
        val first = signIn(FIRST_REDIRECT) { auth.decide(it.id, true) }
        val agent = auth.connections().single()
        assertEquals(200, client.exec(first.access).status.value)
        now += AuthServer.REFRESH_TTL_MS + 1
        assertFalse(auth.isSignedIn(agent.id))

        val second = signIn(SECOND_REDIRECT) { auth.decide(it.id, true, name = "Claude Code 2", target = SignInTarget.Replace(agent.id)) }

        val replaced = auth.connections().single()
        assertEquals(agent.id, replaced.id)
        assertEquals(agent.name, replaced.name)
        assertEquals(second.clientId, replaced.clientId)
        assertTrue(auth.isSignedIn(agent.id))
        callers.clear()
        assertEquals(200, client.exec(second.access).status.value)
        assertEquals(setOf(agent.id), callers.toSet())
        assertEquals(401, client.exec(first.access).status.value)
        assertEquals(400, client.refresh(first.clientId, first.refresh).status.value)
        assertEquals(agent.id, auth.connections().single().id)
    }

    private fun buildMcp(): McpServer {
        val home = createTestFolder("receptor-replace")
        val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/local/bin:/usr/bin:/bin"), ids = testIds()) {}
        val tools = ReceptorTools(
            ReceptorProcessRunner(), audit = { principal, _, _, _ -> callers += principal.connectionId }, grants = RecordingCallGrants(), images = JvmImageCodec,
            frontHomes = FrontHomes(home), sandboxes = ShellSandboxes(shell, home, File(home, "tmp")), recordInputFailure = {}, ids = testIds(),
        )
        return McpServer(tools, "receptor", "test", ToolDefs::instructions, {})
    }

    private suspend fun ApplicationTestBuilder.signIn(redirect: String, decide: (PendingAuthorization) -> Unit): SignedIn {
        val noFollow = createClient { followRedirects = false }
        val reg = json(noFollow.post("/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"client_name":"Claude Code","redirect_uris":["$redirect"]}""")
        }.bodyAsText())
        val clientId = reg["client_id"]!!.jsonPrimitive.content
        val encodedRedirect = java.net.URLEncoder.encode(redirect, Charsets.UTF_8)
        noFollow.get("/authorize?response_type=code&client_id=$clientId&redirect_uri=$encodedRedirect" +
            "&code_challenge=${sha256B64Url(verifier)}&code_challenge_method=S256&state=s1&resource=http%3A%2F%2Flocalhost%2Fmcp")
        val pending = pendings.last()
        decide(pending)
        val location = noFollow.get("/authorize/wait?id=${pending.id}").headers[HttpHeaders.Location]!!
        val code = Regex("code=([^&]+)").find(location)!!.groupValues[1]
        val tokens = json(noFollow.submitForm("/token", parameters {
            append("grant_type", "authorization_code"); append("code", code); append("client_id", clientId)
            append("redirect_uri", redirect); append("code_verifier", verifier)
        }).bodyAsText())
        return SignedIn(clientId, tokens["access_token"]!!.jsonPrimitive.content, tokens["refresh_token"]!!.jsonPrimitive.content)
    }

    private suspend fun HttpClient.exec(token: String): HttpResponse = post("/mcp") {
        header(HttpHeaders.Authorization, "Bearer $token")
        header("MCP-Protocol-Version", "2026-07-28")
        header("Mcp-Method", "tools/call")
        header("Mcp-Name", "exec")
        header(HttpHeaders.Accept, "application/json")
        contentType(ContentType.Application.Json)
        setBody("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"exec","arguments":{"cmd":"echo hi","timeout_s":10},"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}""")
    }

    private suspend fun HttpClient.refresh(clientId: String, token: String): HttpResponse = submitForm("/token", parameters {
        append("grant_type", "refresh_token"); append("refresh_token", token); append("client_id", clientId)
    })

    private companion object {
        const val FIRST_REDIRECT = "http://localhost:5555/callback"
        const val SECOND_REDIRECT = "http://localhost:6666/callback"
    }
}

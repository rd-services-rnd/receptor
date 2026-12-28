package receptor.server.http

import receptor.core.files.FrontHome
import receptor.shell.FrontHomes
import receptor.core.testIds
import receptor.core.wire.ExecMode
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.writeFully
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.auth.PairingWindow
import receptor.core.mcp.McpServer
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName
import receptor.core.mcp.ToolRefusalText
import receptor.core.cli.Caller
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.ConfirmRequest
import receptor.core.policy.Policy
import receptor.core.policy.RequestKind
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.sha256B64Url
import receptor.server.files.JvmImageCodec
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.RecordingCallGrants
import receptor.server.mcp.ReceptorProcessRunner
import receptor.server.mcp.ToolAdmission
import receptor.server.mcp.ToolAudit
import receptor.server.mcp.ToolDefs
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EndToEndTest : EndToEndFixture() {
    private val asked = mutableListOf<ConfirmRequest>()
    private val askMeFirst = Policy({ asked += it; Answer.DECLINED }, Sessions(receptor.core.Clock { 0 }), object : Settings {
        override fun findAgent(connectionId: String) = AgentMode.ASK_ME_FIRST.settings
        override fun isAgentPaused(connectionId: String) = false
        override val ownerName = "Sam"
    }, receptor.core.Clock { 0 })
    private val askingAudit = object : ToolAudit {
        override suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String) { audit += "${principal.connectionId} ${tool.key} $detail $outcome" }
        override suspend fun recordBeforeRunning(principal: Principal, tool: ToolName, detail: String, outcome: String): ToolAdmission {
            if (tool == ToolName.VIEW) {
                askMeFirst.admitView(Caller(principal.connectionId, principal.clientName, principal.grant), detail)?.let { return ToolAdmission.Refused(ToolRefusalText.build(it)) }
            }
            record(principal, tool, detail, outcome)
            return ToolAdmission.Recorded
        }
    }
    private val askingMcp = McpServer(
        ReceptorTools(ReceptorProcessRunner(), audit = askingAudit, grants = RecordingCallGrants(), images = JvmImageCodec, frontHomes = FrontHomes(home), recordInputFailure = inputFailures::add, ids = testIds()),
        "receptor", "test", ToolDefs::instructions, inputFailures::add,
    )

    @Test fun unauthenticatedGetsChallenge() = app {
        val r = client.post("/mcp") { setBody("{}") }
        assertEquals(401, r.status.value)
        assertTrue(r.headers[HttpHeaders.WWWAuthenticate]!!.contains("resource_metadata=\"http://localhost/.well-known/oauth-protected-resource/mcp\""))
        val prm = json(client.get("/.well-known/oauth-protected-resource/mcp").bodyAsText())
        assertEquals("http://localhost/mcp", prm["resource"]!!.jsonPrimitive.content)
        val asm = json(client.get("/.well-known/oauth-authorization-server").bodyAsText())
        assertEquals("http://localhost/token", asm["token_endpoint"]!!.jsonPrimitive.content)
        assertEquals(405, client.get("/mcp").status.value)
    }

    @Test fun theMcpAddressOpenedInABrowserSaysWhatItIsForAndKeepsTheAnswerMcpClientsRead() = app {
        for (response in listOf(client.get("/mcp"), client.delete("/mcp"))) {
            assertEquals(405, response.status.value)
            assertEquals("POST", response.headers[HttpHeaders.Allow])
            assertEquals(ContentType.Text.Plain, ContentType.parse(response.headers[HttpHeaders.ContentType]!!).withoutParameters())
            assertEquals("This address is for your AI app, not a browser.\nTo connect the app to your phone, add this address to it.\n", response.bodyAsText())
        }
    }

    @Test fun signInWithTheConnectScreenClosedSendsTheBrowserToThePhone() = app {
        val reg = json(client.post("/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"client_name":"Claude","redirect_uris":["http://localhost:5555/callback"]}""")
        }.bodyAsText())
        val clientId = reg["client_id"]!!.jsonPrimitive.content
        pairing.release()
        pairingNow += PairingWindow.GRACE_MS
        val page = client.get("/authorize?response_type=code&client_id=$clientId&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcallback" +
            "&code_challenge=${sha256B64Url("v".repeat(64))}&code_challenge_method=S256&resource=http%3A%2F%2Flocalhost%2Fmcp")
        assertEquals(400, page.status.value)
        assertTrue(page.bodyAsText().contains("Open Receptor on your phone and tap Connect an agent, then try again."))
        assertTrue(pendings.isEmpty())
    }

    @Test fun signInAndRunCommands() = app {
        val token = signIn()
        val tools = json(client.mcp(token, "tools/list").bodyAsText())["result"]!!.jsonObject["tools"]!!.jsonArray
        assertEquals(listOf("exec", "view"), tools.map { it.jsonObject["name"]!!.jsonPrimitive.content })

        val r = client.exec(token, "echo hello; echo oops >&2; exit 3")
        val s = r["structuredContent"]!!.jsonObject
        assertEquals(3, s["exit_code"]!!.jsonPrimitive.int)
        assertEquals("hello\noops\n", s["output"]!!.jsonPrimitive.content)
        assertTrue(r["isError"]!!.jsonPrimitive.boolean)
        assertTrue(audit.any { it.endsWith("exit 3") })

        val home = client.exec(token, "pwd; echo \$HOME")["structuredContent"]!!.jsonObject["output"]!!.jsonPrimitive.content
        assertEquals(2, home.lines().filter { it.isNotEmpty() && File(it).canonicalPath == this@EndToEndTest.home.canonicalPath }.size)
    }

    @Test fun signInAsksForNoScopeAndTheMetadataAdvertisesNone() = app {
        assertNull(json(client.get("/.well-known/oauth-protected-resource/mcp").bodyAsText())["scopes_supported"])
        assertNull(json(client.get("/.well-known/oauth-authorization-server").bodyAsText())["scopes_supported"])
        assertTrue("scope=" !in client.post("/mcp") { setBody("{}") }.headers[HttpHeaders.WWWAuthenticate]!!)
        val token = signIn()
        assertEquals(0, client.exec(token, "true")["structuredContent"]!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
    }

    @Test fun underAskMeFirstAViewAsksTheOwnerAndADeclineShowsNothing() = app(askingMcp) {
        callerExecMode = ExecMode.RECEPTOR
        val token = signIn()
        val connection = auth.connections().single()
        val callerHome = FrontHomes(home).getFolders(FrontHome.parse(connection.id)).home.apply { mkdirs() }
        File(callerHome, "secret.txt").writeText("the spare key is in the lockbox\n")
        val r = json(client.mcp(token, "tools/call", """"name":"view","arguments":{"path":"secret.txt"}""", "view").bodyAsText())["result"]!!.jsonObject
        assertTrue(r["isError"]!!.jsonPrimitive.boolean)
        assertTrue(r.toString().contains("declined"), r.toString())
        assertTrue("lockbox" !in r.toString())
        assertEquals(RequestKind.STEP, asked.single().kind)
        assertEquals("view ${File(callerHome, "secret.txt").path}", asked.single().action)
        assertTrue(audit.none { " view " in it })
    }

    @Test fun withoutAShellExecRunsOneReceptorCommandOrABatchAndRefusesAPipe() = app(receptorOnlyMcp) {
        callerExecMode = ExecMode.RECEPTOR
        val token = signIn()
        val status = client.exec(token, "receptor status")["structuredContent"]!!.jsonObject
        assertEquals(0, status["exit_code"]!!.jsonPrimitive.int)
        assertTrue(status["output"]!!.jsonPrimitive.content.startsWith("[status]\n"))

        val batch = client.exec(token, "receptor batch <<'EOF'\nsms send Sam \"Dinner at 7\"\nEOF")["structuredContent"]!!.jsonObject
        assertEquals(0, batch["exit_code"]!!.jsonPrimitive.int)
        assertTrue(batch["output"]!!.jsonPrimitive.content.startsWith("[batch]\n"))
        assertTrue(batch["output"]!!.jsonPrimitive.content.endsWith("stdin:sms send Sam \"Dinner at 7\"\n"))

        val pipe = client.exec(token, "receptor status | jq .")
        assertTrue(pipe["isError"]!!.jsonPrimitive.boolean)
        assertEquals(77, pipe["structuredContent"]!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
        assertEquals("receptor: no-shell: `|` can't be used here.", pipe["structuredContent"]!!.jsonObject["output"]!!.jsonPrimitive.content.lines().first())
        assertTrue(audit.last().endsWith(" refused: no-shell"))
    }

    @Test fun timeoutKillsTheWholeGroup() = app {
        val token = signIn()
        val marker = File(home, "survived")
        val started = System.currentTimeMillis()
        val r = client.exec(token, "(sleep 3; touch ${marker.absolutePath}) & sleep 30", timeout = 1)
        assertEquals(124, r["structuredContent"]!!.jsonObject["exit_code"]!!.jsonPrimitive.int)
        assertTrue(System.currentTimeMillis() - started < 10_000)
        Thread.sleep(3500)
        assertTrue(!marker.exists(), "background child should have been killed")
    }

    @Test fun bigOutputIsCutAndSaved() = app {
        val token = signIn()
        val s = client.exec(token, "seq 1 200000")["structuredContent"]!!.jsonObject
        assertTrue(s["truncated"]!!.jsonPrimitive.boolean)
        val out = s["output"]!!.jsonPrimitive.content
        assertTrue(out.startsWith("1\n2\n3\n")); assertTrue(out.trimEnd().endsWith("200000"))
        assertTrue(out.length < 20_000)
        val path = assertNotNull(s["output_path"]?.jsonPrimitive?.content)
        assertEquals((1..200000).joinToString("\n") + "\n", File(path).readText())
    }

    @Test fun streamsWithKeepAlive() = app {
        val token = signIn()
        val r = client.mcp(token, "tools/call", """"name":"exec","arguments":{"cmd":"sleep 1; echo done"}""", "exec", sse = true)
        assertEquals("text/event-stream", r.headers[HttpHeaders.ContentType]!!.substringBefore(';'))
        val body = r.bodyAsText()
        assertTrue(body.contains(":\n\n"), "keep-alive comment expected")
        val data = body.lines().last { it.startsWith("data: ") }.removePrefix("data: ")
        assertEquals("done\n", json(data)["result"]!!.jsonObject["structuredContent"]!!.jsonObject["output"]!!.jsonPrimitive.content)
    }

    @Test fun `paused bearer requests ask clients to retry and keep their sign-in`() = app {
        val token = signIn()
        isOpen = false
        val paused = client.mcp(token, "tools/list")
        assertEquals(503, paused.status.value)
        assertEquals("60", paused.headers[HttpHeaders.RetryAfter])
        assertNull(paused.headers[HttpHeaders.WWWAuthenticate])
        assertEquals(
            """{"error":"temporarily_unavailable","error_description":"Receptor is paused on the phone"}""",
            paused.bodyAsText(),
        )
        val pausedUnknown = client.mcp("invalid", "tools/list")
        assertEquals(503, pausedUnknown.status.value)
        assertNull(pausedUnknown.headers[HttpHeaders.WWWAuthenticate])
        val unsigned = client.post("/mcp") { setBody("{}") }
        assertEquals(401, unsigned.status.value)
        assertNotNull(unsigned.headers[HttpHeaders.WWWAuthenticate])
        isOpen = true
        assertEquals(200, client.mcp(token, "tools/list").status.value)
        val invalid = client.mcp("invalid", "tools/list")
        assertEquals(401, invalid.status.value)
        assertTrue(invalid.headers[HttpHeaders.WWWAuthenticate]!!.contains("invalid_token"))
    }

    @Test fun unknownHostsAreMisdirected() = app {
        for (host in listOf("evil.example", "rebind.attacker.example:8977", "localhost:8978", "127.0.0.2")) {
            val response = client.get("/.well-known/oauth-authorization-server") { header(HttpHeaders.Host, host) }
            assertEquals(421, response.status.value, host)
            assertTrue(host !in response.bodyAsText())
        }
        assertEquals(421, client.post("/register") { header(HttpHeaders.Host, "evil.example"); setBody("{}") }.status.value)
        assertEquals(421, client.post("/mcp") { header(HttpHeaders.Host, "evil.example"); setBody("{}") }.status.value)
    }

    @Test fun originMustBeAKnownHostOnEveryRoute() = app {
        val register = client.post("/register") {
            header(HttpHeaders.Origin, "http://evil.example")
            contentType(ContentType.Application.Json)
            setBody("""{"client_name":"Page","redirect_uris":["http://localhost:5555/callback"]}""")
        }
        assertEquals(403, register.status.value)
        assertEquals(403, client.post("/token") { header(HttpHeaders.Origin, "http://evil.example"); setBody("grant_type=x") }.status.value)
        assertEquals(200, client.get("/") { header(HttpHeaders.Origin, "http://localhost") }.status.value)
    }

    @Test fun aChunkedMcpBodyOver4MbIsRefusedWhileReading() = app {
        val token = signIn()
        val body = object : io.ktor.http.content.OutgoingContent.WriteChannelContent() {
            override val contentType = ContentType.Application.Json
            override suspend fun writeTo(channel: io.ktor.utils.io.ByteWriteChannel) {
                val chunk = ByteArray(64 * 1024) { ' '.code.toByte() }
                repeat(5 * 16) { channel.writeFully(chunk, 0, chunk.size) }
            }
        }
        val r = client.post("/mcp") { header(HttpHeaders.Authorization, "Bearer $token"); setBody(body) }
        assertEquals(413, r.status.value)
        assertEquals(200, client.mcp(token, "tools/list").status.value)
    }

    @Test fun wrongOriginRefused() = app {
        val token = signIn()
        val r = client.post("/mcp") { header(HttpHeaders.Authorization, "Bearer $token"); header(HttpHeaders.Origin, "https://evil.example"); setBody("{}") }
        assertEquals(403, r.status.value)
    }
}

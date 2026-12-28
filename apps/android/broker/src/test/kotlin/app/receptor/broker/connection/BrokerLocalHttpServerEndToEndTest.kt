package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.sandbox.CodeRuns
import app.receptor.broker.commands.CommandAdmission
import app.receptor.broker.commands.InProcessCommands
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.channels.FileChannel
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.auth.AuthReply
import receptor.core.auth.AuthServer
import receptor.core.auth.AuthorizeReply
import receptor.core.auth.CallGrants
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.PairingWindow
import receptor.core.auth.PendingAuthorization
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.http.TailnetNameMemory
import receptor.core.mcp.Principal
import receptor.core.policy.AgentMode
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxRunFrame
import receptor.core.sandbox.SandboxSlot
import receptor.core.sha256B64Url
import receptor.core.testIds
import receptor.core.wire.BrokerRequest
import receptor.core.wire.CallGrantReply
import receptor.core.wire.CallTarget
import receptor.core.wire.ExecMode
import receptor.core.wire.GrantPresenter
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeInstance
import receptor.core.wire.ToolRecordReply
import receptor.core.wire.WaitingReply
import receptor.server.broker.BrokerCalls
import receptor.server.direct.HostStatus
import receptor.server.egress.EgressPolicyClient
import receptor.server.egress.EgressTracker
import receptor.server.http.LocalHttpServer
import receptor.server.http.LocalHttpServerConfig
import receptor.server.mcp.Busy
import receptor.server.mcp.SandboxStream
import receptor.server.mcp.Sandboxes
import receptor.shell.FrontHomes
import receptor.shell.ImageCodec
import receptor.shell.RenderedImage

class BrokerLocalHttpServerEndToEndTest {
    private val base: File = Files.createTempDirectory("receptor-broker-e2e-test").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val failures = mutableListOf<String>()
    private val clock = Clock(System::currentTimeMillis)
    private val ids = testIds()
    private val localFront = PeerInstance(Peer(PeerApp.Front, 10_200), RuntimeInstance.parse("local1"))
    private val grants = CallGrants(clock, ids)
    private val pendings = mutableListOf<PendingAuthorization>()
    private val pairing = PairingWindow(Clock { 0L }).apply { hold() }
    private var usesCode = false
    private val slot = SandboxAssignment(SandboxSlot.OFFLINE1, 12345, "assigned")
    private val requests = mutableListOf<CodeRunRequest>()
    private var ended = false
    private val auth = AuthServer(
        store = MemoryOAuthStore(),
        onPending = { pendings += it },
        gate = { null },
        recordInputFailure = failures::add,
        clock = clock,
        ids = ids,
        pairing = pairing,
        findExecMode = { if (usesCode) ExecMode.SHELL else ExecMode.RECEPTOR },
    )
    private val audits = mutableListOf<Pair<String, String>>()
    private val policy = Policy(
        confirmer = { error("Test command must not ask") },
        sessions = Sessions(clock),
        settings = object : Settings {
            override fun findAgent(connectionId: String) = AgentMode.CAREFUL.settings
            override fun isAgentPaused(connectionId: String) = false
            override val ownerName = "Sam"
        },
        clock = clock,
    )
    private val registry = BrokerCommands.registry(BrokerApp(), { Features(Feature.entries.toSet()) }, policy)
    private val admission = CommandAdmission(
        callGrants = grants,
        findConnectionForGrant = auth::connectionForGrant,
        findAgent = { AgentMode.CAREFUL.settings },
        findSandbox = { null },
        isAgentPaused = { false },
        getOwnerName = { "Sam" },
        isPaused = { false },
        findAgentPauseRefusal = policy::findAgentPauseRefusal,
        getCommands = { registry },
        recordCommand = { _, _, _ -> },
    )
    private val runner = InProcessReceptorRunner(InProcessCommands(admission, clock, ids, failures::add), localFront)
    private val transport = InProcessBrokerTransport { request ->
        when (request) {
            is BrokerRequest.Register -> ReceptorJson.encodeToJsonElement(AuthReply.serializer(), auth.register(request.metadata, request.source))
            is BrokerRequest.Authorize -> ReceptorJson.encodeToJsonElement(
                AuthorizeReply.serializer(),
                auth.authorize(request.params, request.clientMetadata, request.issuer, request.resource, request.source),
            )
            is BrokerRequest.Poll -> ReceptorJson.encodeToJsonElement(AuthorizeReply.serializer(), auth.poll(request.pendingId))
            is BrokerRequest.Token -> ReceptorJson.encodeToJsonElement(
                AuthReply.serializer(),
                auth.token(request.form, request.basic, request.resource),
            )
            BrokerRequest.Available -> JsonPrimitive(auth.available())
            is BrokerRequest.Check -> auth.check(request.token, request.resource)
                ?.let { ReceptorJson.encodeToJsonElement(Principal.serializer(), it) } ?: JsonNull
            is BrokerRequest.Audit -> {
                audits += request.tool to request.outcome
                ToolRecordReply.Recorded.toWire()
            }
            is BrokerRequest.CreateGrant -> {
                val presenter = if (usesCode) GrantPresenter.AnyInstanceOf(slot.peer, slot.id) else GrantPresenter.Instance(localFront)
                val grant = grants.create(request.connectionGrant, localFront, presenter, request.lifetimeMs)
                CallGrantReply.Granted(grant, if (usesCode) CallTarget.Sandbox(slot.slot) else CallTarget.Receptor).toWire()
            }
            is BrokerRequest.ExtendGrant -> JsonPrimitive(grants.extend(request.grant, localFront, request.lifetimeMs))
            is BrokerRequest.EndGrant -> {
                grants.delete(request.grant)
                JsonPrimitive(true)
            }
            is BrokerRequest.Waiting -> WaitingReply.toWire(null)
            is BrokerRequest.Summary -> JsonNull
            else -> error("Unexpected request: $request")
        }
    }
    private val brokerCalls = BrokerCalls(transport, failures::add, clock)
    private val status = MutableStateFlow(HostStatus())
    private val server = LocalHttpServer(
        LocalHttpServerConfig(
            createRunner = { runner },
            transport = transport,
            brokerCalls = brokerCalls,
            images = object : ImageCodec {
                override fun render(channel: FileChannel, maxPx: Int, crop: IntArray?): RenderedImage? = null
            },
            scope = scope,
            busy = Busy.None,
            frontHomes = FrontHomes(File(base, "files").apply { mkdirs() }),
            ids = ids,
            sandboxes = object : Sandboxes by Sandboxes.None {
                override fun findHome(slot: SandboxSlot) = base.path

                override suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream? {
                    val assignment = this@BrokerLocalHttpServerEndToEndTest.slot
                    assertEquals(assignment.slot, slot)
                    val grant = grants.findSandboxGrant(run.call.grant, localFront, assignment) ?: return null
                    return CodeRuns().start(assignment, run, false, { auth.connectionForGrant(grant) != null }, Closeable { ended = true }) {
                        requests += CodeRunRequest.parse(it)
                        val result = SandboxRunFrame.Finished(0, "sandbox output", false, durationMs = 1, timedOut = false)
                        SandboxStream(SandboxRunFrame.encode(result).byteInputStream(), ByteArrayOutputStream()) {}
                    }
                }
            },
            egress = EgressTracker(EgressPolicyClient.Closed, failures::add),
            versionName = "test",
            tailnetNameMemory = TailnetNameMemory({ null }, {}),
            onTraffic = {},
            uploadStagingDir = File(base, "cache").apply { mkdirs() },
            status = status,
            recordFailure = failures::add,
            port = 0,
            findTailnet = { null },
        ),
    )

    @AfterTest fun tearDown() {
        server.stop()
        scope.cancel()
        base.deleteRecursively()
    }

    @Test fun localHttpServerServesToolsListAndExecReceptorHelpInProcess() = runBlocking {
        server.start()
        val port = server.boundPort
        assertTrue(port > 0)
        assertTrue(status.value.running)
        val baseUrl = "http://127.0.0.1:$port"
        val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()

        val token = signIn(http, baseUrl)

        val toolsResponse = mcp(http, baseUrl, token, "tools/list")
        assertEquals(200, toolsResponse.statusCode(), toolsResponse.body())
        val tools = parseJson(toolsResponse.body())["result"]!!.jsonObject["tools"]!!.jsonArray
            .map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("exec", "view"), tools)

        val execResponse = mcp(
            http,
            baseUrl,
            token,
            method = "tools/call",
            params = """"name":"exec","arguments":{"cmd":"receptor help","timeout_s":10}""",
            name = "exec",
        )
        assertEquals(200, execResponse.statusCode(), execResponse.body())
        val result = parseJson(execResponse.body())["result"]!!.jsonObject
        assertFalse(result["isError"]?.jsonPrimitive?.boolean == true, execResponse.body())
        val structured = result["structuredContent"]!!.jsonObject
        assertEquals(0, structured["exit_code"]!!.jsonPrimitive.int)
        val output = structured["output"]!!.jsonPrimitive.content
        assertTrue(output.contains("Use Receptor on this phone."), output)
        assertTrue(output.contains("Groups:"), output)
        assertTrue(audits.any { it == ("exec" to "started") }, audits.toString())
        assertTrue(audits.any { it == ("exec" to "exit 0") }, audits.toString())
        assertEquals(emptyList(), failures)
    }

    @Test fun authenticatedShellExecUsesTheAssignedSlotAndClosesTheAttachment() = runBlocking {
        usesCode = true
        server.start()
        val url = "http://127.0.0.1:${server.boundPort}"
        val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
        val response = mcp(http, url, signIn(http, url), "tools/call",
            params = """"name":"exec","arguments":{"cmd":"pwd","timeout_s":10}""", name = "exec")
        val result = parseJson(response.body())["result"]!!.jsonObject
        assertEquals("sandbox output", result["structuredContent"]?.jsonObject?.get("output")?.jsonPrimitive?.content, response.body())
        assertEquals("pwd", requests.single().cmd)
        assertTrue(ended)
        assertTrue(audits.contains("exec" to "exit 0"))
        assertEquals(emptyList(), failures)
    }

    private fun signIn(http: HttpClient, baseUrl: String): String {
        val register = http.send(
            HttpRequest.newBuilder(URI.create("$baseUrl/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""{"client_name":"Claude Code","redirect_uris":["http://localhost:5555/callback"]}"""))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(201, register.statusCode(), register.body())
        val clientId = parseJson(register.body())["client_id"]!!.jsonPrimitive.content
        val verifier = "v".repeat(64)
        val resource = URLEncoder.encode("$baseUrl/mcp", Charsets.UTF_8)
        val redirect = URLEncoder.encode("http://localhost:5555/callback", Charsets.UTF_8)
        val authorize = http.send(
            HttpRequest.newBuilder(
                URI.create("$baseUrl/authorize?response_type=code&client_id=$clientId&redirect_uri=$redirect&code_challenge=${sha256B64Url(verifier)}&code_challenge_method=S256&state=s1&resource=$resource"),
            ).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, authorize.statusCode(), authorize.body())
        val pending = pendings.last()
        auth.decide(pending.id, true)
        val done = http.send(
            HttpRequest.newBuilder(URI.create("$baseUrl/authorize/wait?id=${pending.id}")).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(302, done.statusCode(), done.body())
        val location = done.headers().firstValue("location").orElseThrow()
        val code = Regex("code=([^&]+)").find(location)!!.groupValues[1]
        val form = "grant_type=authorization_code&code=$code&client_id=$clientId&redirect_uri=$redirect&code_verifier=$verifier"
        val tokenReply = http.send(
            HttpRequest.newBuilder(URI.create("$baseUrl/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, tokenReply.statusCode(), tokenReply.body())
        return parseJson(tokenReply.body())["access_token"]!!.jsonPrimitive.content
    }

    private fun mcp(http: HttpClient, baseUrl: String, token: String, method: String, params: String = "", name: String? = null): HttpResponse<String> {
        val body = """{"jsonrpc":"2.0","id":1,"method":"$method","params":{$params${if (params.isEmpty()) "" else ","}"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""
        val builder = HttpRequest.newBuilder(URI.create("$baseUrl/mcp"))
            .header("Authorization", "Bearer $token")
            .header("MCP-Protocol-Version", "2026-07-28")
            .header("Mcp-Method", method)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
        name?.let { builder.header("Mcp-Name", it) }
        return http.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun parseJson(text: String): JsonObject = ReceptorJson.parseToJsonElement(text).jsonObject
}

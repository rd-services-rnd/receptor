package receptor.server.hosted

import receptor.shell.FrontHomes
import receptor.shell.Shell
import receptor.shell.ShellConfig
import receptor.core.history.History
import receptor.core.testIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.FailureRecorder
import receptor.core.audit.ActivityPage
import receptor.core.connection.ConnectionHealthPage
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import receptor.core.remote.NarrowResult
import receptor.core.auth.AuthServer
import receptor.core.auth.MemoryOAuthStore
import receptor.core.auth.SignInSource
import receptor.core.mcp.McpServer
import receptor.core.sha256B64Url
import receptor.core.audit.ActivityPageRequest
import receptor.server.files.FileLinks
import receptor.server.files.JvmImageCodec
import receptor.server.http.HttpConfig
import receptor.server.http.heldPairingWindow
import receptor.server.http.testHosts
import receptor.server.mcp.CallGrantIssuer
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.RecordingCallGrants
import receptor.server.mcp.ReceptorProcessRunner
import receptor.server.mcp.ShellSandboxes
import receptor.server.mcp.ToolAudit
import receptor.server.mcp.ToolDefs
import java.io.File

internal fun buildTestAuthServer(store: MemoryOAuthStore = MemoryOAuthStore()) =
    AuthServer(store, onPending = {}, gate = { null }, recordInputFailure = {}, clock = receptor.core.Clock(System::currentTimeMillis), ids = testIds(), pairing = heldPairingWindow(), findExecMode = { receptor.core.wire.ExecMode.SHELL })

internal fun buildTestMcpServer(home: File, scope: CoroutineScope, audit: ToolAudit, grants: CallGrantIssuer): McpServer {
    val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/local/bin:/usr/bin:/bin"), ids = testIds()) {}
    return McpServer(
        ReceptorTools(ReceptorProcessRunner(), audit = audit, grants = grants, scope = scope, images = JvmImageCodec, frontHomes = FrontHomes(home), sandboxes = ShellSandboxes(shell, home, File(home, "tmp")), recordInputFailure = {}, ids = testIds()),
        "receptor", "test", ToolDefs::instructions, {},
    )
}

internal fun buildTestGatewayLink(
    home: File,
    scope: CoroutineScope,
    auth: AuthServer = buildTestAuthServer(),
    files: FileLinks? = null,
    recordFailure: FailureRecorder = {},
    readActivityPage: suspend (ActivityPageRequest) -> ActivityPage = { ActivityPage(emptyList(), more = false) },
    readConnectionHealth: suspend () -> ConnectionHealthPage = { ConnectionHealthPage(emptyList()) },
    history: History = History.None,
    audit: ToolAudit = ToolAudit { _, _, _, _ -> },
): GatewayLink {
    val mcp = buildTestMcpServer(home, scope, audit, RecordingCallGrants())
    return GatewayLink(HttpConfig(mcp, auth, recordInputFailure = {}, allowedHosts = { testHosts() }, files = files, history = history), "https://mcp.example.test", scope, {}, readActivityPage, readConnectionHealth, { NarrowResult.REFUSED }, recordFailure)
}

internal suspend fun signInForTest(auth: AuthServer, resource: String): String {
    val clientId = auth.register(buildJsonObject {
        put("client_name", "Claude")
        put("redirect_uris", JsonArray(listOf(JsonPrimitive("http://localhost:5555/callback"))))
    }).body["client_id"]!!.jsonPrimitive.content
    val verifier = "v".repeat(64)
    val state = receptor.core.sha256Hex(clientId).take(32)
    val params = mapOf(
        "response_type" to "code", "client_id" to clientId, "redirect_uri" to "http://localhost:5555/callback",
        "code_challenge" to sha256B64Url(verifier), "code_challenge_method" to "S256", "state" to state, "resource" to resource,
    )
    val issuer = resource.removeSuffix("/mcp")
    val pendingId = auth.authorize(params, null, issuer, resource, SignInSource.fromGateway("""{"id":"$state","name":"Pixel","ttlMs":60000}""")).pendingId!!
    auth.decide(pendingId, true)
    val code = Regex("code=([^&]+)").find(auth.poll(pendingId).redirect!!)!!.groupValues[1]
    val tokens = auth.token(mapOf(
        "grant_type" to "authorization_code", "code" to code, "client_id" to clientId,
        "redirect_uri" to "http://localhost:5555/callback", "code_verifier" to verifier,
    ), null, resource)
    return tokens.body["access_token"]!!.jsonPrimitive.content
}

internal val grantedSignInForTest = GatewaySignIn.Granted(
    GatewayGrant.parse("user_owner1.${"c".repeat(64)}")!!,
    "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
)

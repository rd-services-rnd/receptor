package app.receptor.broker

import android.util.Log
import app.receptor.broker.phone.FilesReceive
import app.receptor.broker.phone.FilesShare
import app.receptor.broker.storage.SqlOAuthStore
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.connection.HostedKind
import receptor.core.files.FrontHome
import receptor.core.files.PathKind
import receptor.core.wire.RuntimeHeartbeat

object FileLinkChecks {
    private const val ACTOR = "boundary-file-link"
    private const val GATEWAY_ORIGIN = "https://gateway.example.test"
    private const val GATEWAY_URL = "$GATEWAY_ORIGIN/mcp"
    private val ROUTE_PREFIX = "0123456789ab.${"c".repeat(32)}."
    private const val TAILSCALE_BASE = "http://100.64.0.2:8977"
    private const val TOKEN_PREFIX_LENGTH = 8
    private const val SHARED_PATH = "/sdcard/Download/boundary-share.txt"
    private val SHARED_PATH_KINDS = mapOf(SHARED_PATH to PathKind.FILE)

    suspend fun verify(app: BrokerApp): Int {
        val prefs = app.prefs
        val home = java.io.File(app.filesDir, FrontHome.parse(ACTOR).home).path
        val before = listOf(prefs.hostedKind, prefs.gatewayUrl, prefs.hostedUrl)
        val heartbeat = app.runtimeHeartbeat
        app.createTestConnection(ACTOR)
        java.io.File(SHARED_PATH).writeText("shared")
        try {
            app.shellHeartbeats.forget()
            prefs.hostedKind = HostedKind.GATEWAY
            prefs.gatewayUrl = GATEWAY_ORIGIN
            prefs.hostedUrl = GATEWAY_URL
            val refusal = "receptor %s: unavailable: This phone has no address a link could point to.\n" +
                "hint: ${prefs.ownerName.replaceFirstChar { it.uppercase() }} can set one up in Receptor, under Connections, How they reach it.\n"
            checkRefused(home, FilesShare(app), listOf(SHARED_PATH), refusal.format("files share"))
            checkRefused(home, FilesReceive(app), emptyList(), refusal.format("files receive"))
            app.shellHeartbeats.record(RuntimeHeartbeat.parse(buildJsonObject {
                put("hosted_url", GATEWAY_URL)
                put(RuntimeHeartbeat.HOSTED_ROUTE_KEY, ROUTE_PREFIX)
            }))
            val gatewayShared = checkLinked(home, FilesShare(app), listOf(SHARED_PATH), "$GATEWAY_ORIGIN/f/$ROUTE_PREFIX")
            val gatewayReceived = checkLinked(home, FilesReceive(app), emptyList(), "$GATEWAY_ORIGIN/u/$ROUTE_PREFIX")
            app.links.revoke(ACTOR, gatewayShared)
            app.links.revoke(ACTOR, gatewayReceived)
            app.shellHeartbeats.record(RuntimeHeartbeat.parse(buildJsonObject { put("tailnet_url", TAILSCALE_BASE) }))
            val shared = checkLinked(home, FilesShare(app), listOf(SHARED_PATH), "$TAILSCALE_BASE/f/")
            val received = checkLinked(home, FilesReceive(app), emptyList(), "$TAILSCALE_BASE/u/")
            app.links.revoke(ACTOR, shared)
            app.links.revoke(ACTOR, received)
        } finally {
            java.io.File(SHARED_PATH).delete()
            SqlOAuthStore(app.db, app.sandboxes).deleteConnection(ACTOR)
            if (heartbeat == null) app.shellHeartbeats.forget() else app.shellHeartbeats.record(heartbeat)
            prefs.hostedKind = before[0]
            prefs.gatewayUrl = before[1]
            prefs.hostedUrl = before[2]
        }
        return 6
    }

    private suspend fun checkRefused(home: String, command: Command, rest: List<String>, stderr: String) {
        val io = RecordingIo(SHARED_PATH_KINDS, home = home)
        val code = dispatch(command, rest, io)
        check(code == Exit.UNAVAILABLE) { "${command.name}: expected exit ${Exit.UNAVAILABLE}, got $code" }
        check(io.stderr.toString() == stderr) { "${command.name}: unexpected stderr ${io.stderr}" }
        check(io.stdout.isEmpty()) { "${command.name}: gateway phone printed a link" }
    }

    private suspend fun checkLinked(home: String, command: Command, rest: List<String>, urlPrefix: String): String {
        val io = RecordingIo(SHARED_PATH_KINDS, home = home)
        val code = dispatch(command, rest + "--json", io)
        check(code == Exit.OK) { "${command.name}: expected exit ${Exit.OK}, got ${io.stderr}" }
        val reply: JsonObject = ReceptorJson.parseToJsonElement(io.stdout.toString()).jsonObject
        val url = reply.getValue("url").jsonPrimitive.content
        check(url.startsWith(urlPrefix)) { "${command.name}: link points at the wrong address" }
        return url.removePrefix(urlPrefix).substringBefore('/').take(TOKEN_PREFIX_LENGTH)
    }

    private suspend fun dispatch(command: Command, rest: List<String>, io: RecordingIo): Int =
        CommandRegistry({ Log.w("ReceptorCommands", it) }) { null }.apply { add(command) }
            .dispatch(command.name.split(' ') + rest, Caller(ACTOR, "Test", ""), io)
}

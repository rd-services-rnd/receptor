package receptor.server.mcp

import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.auth.Authority
import receptor.core.http.BodyLimit
import receptor.core.mcp.McpReply
import receptor.core.mcp.McpServer
import receptor.core.mcp.Parsed
import receptor.core.mcp.Principal
import receptor.server.http.HttpExchange
import receptor.server.http.HttpReply
import receptor.server.http.PAUSED_REPLY
import receptor.server.http.ReceivedBody

internal suspend fun answerMcp(mcp: McpServer, authority: Authority, base: String, exchange: HttpExchange, onSignedInCall: suspend (Principal) -> Unit) {
    val token = exchange.header(HttpHeaders.Authorization)
        ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
    val principal = token?.let {
        if (exchange.source() == receptor.core.auth.SignInSource.PUBLIC) authority.checkDirect(it, "$base/mcp")
        else authority.check(it, "$base/mcp")
    }
    if (principal == null && token != null && !authority.available()) {
        return exchange.respond(PAUSED_REPLY)
    }
    if (principal == null) {
        val challenge = "Bearer resource_metadata=\"$base/.well-known/oauth-protected-resource/mcp\"" +
            if (token != null) ", error=\"invalid_token\"" else ""
        return exchange.respond(HttpReply.Json(401, buildJsonObject {
            put("error", if (token == null) "unauthorized" else "invalid_token")
            put("error_description", "Sign in with OAuth; approval happens on the phone")
        }, mapOf(HttpHeaders.WWWAuthenticate to challenge)))
    }
    onSignedInCall(principal)
    val body = when (val received = exchange.receiveBody(BodyLimit.MCP)) {
        is ReceivedBody.Text -> received.value
        ReceivedBody.TooLarge -> return exchange.respond(HttpReply.TooLarge)
    }
    val request = when (val parsed = mcp.parse(body, exchange::header)) {
        is Parsed.Fail -> return exchange.respond(parsed.reply.toHttpReply())
        is Parsed.Ok -> parsed.request
    }
    if (mcp.streams(request) && "text/event-stream" in exchange.header(HttpHeaders.Accept).orEmpty()) {
        return exchange.respondEventStream { send ->
            val reply = mcp.execute(request, principal) { send(it) }
            reply.body?.let { send(it) }
        }
    }
    exchange.respond(mcp.execute(request, principal, null).toHttpReply())
}

internal const val EVENT_STREAM_CACHE_CONTROL = "no-cache"

internal fun toEventStreamMessage(json: JsonObject): String =
    "event: message\ndata: ${ReceptorJson.encodeToString(JsonObject.serializer(), json)}\n\n"

private fun McpReply.toHttpReply(): HttpReply = body?.let { HttpReply.Json(status, it) } ?: HttpReply.Empty(status)

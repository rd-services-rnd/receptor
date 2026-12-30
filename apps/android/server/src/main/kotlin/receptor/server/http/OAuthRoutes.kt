package receptor.server.http

import io.ktor.http.HttpHeaders
import io.ktor.http.parseUrlEncodedParameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import receptor.core.gateway.ApprovalReply
import receptor.core.gateway.DeviceSet
import receptor.core.auth.AuthServer
import receptor.core.auth.ClientIdInput
import receptor.core.auth.ClientMetadataBody
import receptor.core.auth.BasicCredentials
import receptor.core.http.BodyLimit
import receptor.core.FailureRecorder
import receptor.core.auth.Authority
import receptor.core.auth.AuthorizeReply
import receptor.core.auth.SignInSource
import receptor.server.hosted.GatewayExchange
import kotlinx.serialization.json.JsonObject

internal fun Route.oauthRoutes() {
    post(RoutePaths.REGISTER) { answerRegister(call.httpConfig, call.toExchange()) }

    get(RoutePaths.AUTHORIZE) { answerAuthorize(call.httpConfig.authority, call.httpConfig.fetchClientMetadata, call.admittedBase, call.toExchange()) }

    get(RoutePaths.AUTHORIZE_WAIT) { answerAuthorizeWait(call.httpConfig.authority, call.admittedBase, call.toExchange()) }

    post(RoutePaths.TOKEN) { answerToken(call.httpConfig.authority, call.httpConfig.recordInputFailure, call.admittedBase, call.toExchange()) }
}

internal fun ApplicationCall.toExchange() = KtorHttpExchange(this, httpConfig.keepAliveMs)

internal suspend fun answerRegister(config: HttpConfig, exchange: HttpExchange) {
    val body = when (val received = exchange.receiveBody(BodyLimit.REGISTER)) {
        is ReceivedBody.Text -> received.value
        ReceivedBody.TooLarge -> return exchange.respond(HttpReply.TooLarge)
    }
    val metadata = when (val input = ClientMetadataBody.parse(body, config.recordInputFailure)) {
        is ClientMetadataBody.Document -> input.metadata
        ClientMetadataBody.Invalid -> {
            val reply = AuthServer.oauthError(400, "invalid_client_metadata", "Body must be a JSON object")
            return exchange.respond(HttpReply.Json(reply.status, reply.body))
        }
    }
    val reply = config.authority.register(metadata, exchange.source())
    exchange.respond(HttpReply.Json(reply.status, reply.body, NO_STORE_HEADERS))
}

internal suspend fun answerAuthorize(
    authority: Authority,
    fetchClientMetadata: suspend (url: String) -> JsonObject?,
    base: String,
    exchange: HttpExchange,
) {
    val reply = authority.authorizeWithMetadata(exchange.queryParameters(), base, exchange.source(), fetchClientMetadata)
    val isPaused = reply.refusal == receptor.core.audit.SignInRefusal.Authorization.PAUSED.wire && reply.kind == "error"
    exchange.respondApproval(if (isPaused) reply.copy(message = AuthServer.PAIRING_CLOSED) else reply)
}

suspend fun Authority.authorizeWithMetadata(
    params: Map<String, String>,
    base: String,
    source: SignInSource,
    fetchClientMetadata: suspend (url: String) -> JsonObject?,
): AuthorizeReply {
    suspend fun authorize(metadata: JsonObject?) = authorize(params, metadata, base, "$base/mcp", source)

    val initial = authorize(null)
    val clientId = ClientIdInput.parse(params["client_id"])
    if (clientId !is ClientIdInput.MetadataUrl || initial != AuthServer.pageError(AuthServer.APP_NOT_SET_UP)) return initial
    val metadata = if (available()) fetchClientMetadata(clientId.url) else null
    return authorize(metadata ?: JsonObject(emptyMap()))
}

internal suspend fun answerAuthorizeWait(authority: Authority, base: String, exchange: HttpExchange) {
    val id = exchange.queryParameters()["id"]
        ?: return exchange.respondApproval(AuthServer.pageError(AuthServer.INCOMPLETE_LINK))
    exchange.respondApproval(authority.poll(id, base))
}

internal suspend fun answerToken(authority: Authority, recordInputFailure: FailureRecorder, base: String, exchange: HttpExchange) {
    if (receptor.core.auth.AccessKey.appearsIn(exchange.header(HttpHeaders.Authorization).orEmpty())) {
        return exchange.respond(HttpReply.Empty(400))
    }
    val body = when (val received = exchange.receiveBody(BodyLimit.TOKEN)) {
        is ReceivedBody.Text -> received.value
        ReceivedBody.TooLarge -> return exchange.respond(HttpReply.TooLarge)
    }
    val form = body.parseUrlEncodedParameters().entries().associate { it.key to it.value.first() }
    val basic = BasicCredentials.parse(exchange.header(HttpHeaders.Authorization), recordInputFailure)?.toPair()
    val reply = authority.token(form, basic, "$base/mcp")
    val member = exchange is GatewayExchange && exchange.header(DeviceSet.SUPPORT) == DeviceSet.VERSION
    val ref = reply.connectionRef
    val response = if (member && ref != null) {
        JsonObject(reply.body + (DeviceSet.CONNECTION_REF to kotlinx.serialization.json.JsonPrimitive(ref)))
    } else reply.body
    exchange.respond(HttpReply.Json(reply.status, response, NO_STORE_HEADERS))
}

private suspend fun HttpExchange.respondApproval(reply: AuthorizeReply) {
    val isJsonAskedFor = this is GatewayExchange && ApprovalReply.isNamedIn(header(HttpHeaders.Accept))
    respond(if (isJsonAskedFor) reply.toJsonReply() else reply.toHttpReply())
}

private fun AuthorizeReply.toJsonReply(): HttpReply.Json {
    val approval = ApprovalReply.build(this)
    return HttpReply.Json(approval.status.httpStatus, approval.toJson(), NO_STORE_HEADERS + refusalHeaders())
}

private fun AuthorizeReply.refusalHeaders() = refusal?.let { mapOf(receptor.core.audit.SignInRefusal.HEADER to it) }.orEmpty()

private fun AuthorizeReply.toHttpReply(): HttpReply = when (val approval = ApprovalReply.build(this)) {
    is ApprovalReply.Answered -> HttpReply.Redirect(approval.location, refusalHeaders())
    is ApprovalReply.Waiting -> buildPage(
        approval.status.httpStatus, "Approve on your phone",
        "<b>${esc(clientName ?: "An app")}</b> wants to connect." +
            (approval.matchNumber?.let { "</p><p>Choose this number on your phone.</p><p class=\"match\">${esc(it)}" } ?: ""),
        refreshTo = "${RoutePaths.AUTHORIZE_WAIT}?id=${java.net.URLEncoder.encode(approval.id, Charsets.UTF_8)}",
    )
    is ApprovalReply.Refused ->
        buildPage(approval.status.httpStatus, "Can't connect", esc(message ?: "Something went wrong.")).let { it.copy(headers = it.headers + refusalHeaders()) }
}

package receptor.server.http

import receptor.core.wire.TrafficPath
import io.ktor.http.ContentType
import io.ktor.http.withCharset
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.plugins.origin
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.ApplicationSendPipeline
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.util.AttributeKey
import io.ktor.util.pipeline.PipelineContext
import io.ktor.server.application.PipelineCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.history.History
import receptor.core.history.HistoryEvent
import receptor.core.http.HostAdmission
import receptor.core.http.HostAllowList
import receptor.core.http.HttpOriginInput
import receptor.core.auth.Authority
import receptor.core.mcp.McpServer
import receptor.core.FailureRecorder
import receptor.server.broker.BrokerCalls
import receptor.server.files.FileLinks
import receptor.server.files.fileRoutes
import receptor.server.mcp.Busy
import receptor.server.mcp.answerMcp

class HttpConfig(
    val mcp: McpServer,
    val authority: Authority,
    val recordInputFailure: FailureRecorder,
    val allowedHosts: () -> HostAllowList,
    val onTraffic: (path: TrafficPath) -> Unit = {},
    val fetchClientMetadata: suspend (url: String) -> JsonObject? = { null },
    val keepAliveMs: Long = DEFAULT_KEEP_ALIVE_MS,
    val files: FileLinks? = null,
    val busy: Busy = Busy.None,
    val addressCheckKey: () -> String? = { null },
    val deviceSetBroker: BrokerCalls? = null,
    val history: History = History.None,
)

fun Application.receptorModule(config: HttpConfig) = receptorModule(ActiveCalls()) { config }

internal fun Application.receptorModule(calls: ActiveCalls, findConfig: () -> HttpConfig?) {
    intercept(ApplicationCallPipeline.Setup) {
        val config = findConfig()
        if (config == null) {
            call.respondHttpReply(PAUSED_REPLY)
            finish()
            return@intercept
        }
        call.attributes.put(HTTP_CONFIG, config)
        config.busy.begin()
        try {
            calls.track { proceedWithTrace(config.history) }
        } finally {
            config.busy.end()
        }
    }
    sendPipeline.intercept(ApplicationSendPipeline.After) {
        call.attributes.getOrNull(HISTORY_TRACE)?.reply(call.response.status()?.value ?: 200)
    }
    intercept(ApplicationCallPipeline.Plugins) {
        if (call.request.queryParameters.entries().any { (name, values) ->
                receptor.core.auth.AccessKey.appearsIn(name) || values.any(receptor.core.auth.AccessKey::appearsIn)
            }) {
            call.respondText("", status = HttpStatusCode.BadRequest)
            finish()
            return@intercept
        }
        val input = call.parseOriginInput()
        val hosts = call.httpConfig.allowedHosts()
        when (val admission = hosts.admit(input)) {
            HostAdmission.Refused -> {
                call.respondText("This address isn't known to Receptor.\n", status = HttpStatusCode.fromValue(MISDIRECTED_REQUEST))
                finish()
            }
            is HostAdmission.Admitted -> {
                val origin = call.request.header(HttpHeaders.Origin)
                if (origin != null && !hosts.isOriginAllowed(origin)) {
                    call.respondJson(403, McpServer.errorReply(403, null, -32600, "Origin not allowed").body!!)
                    finish()
                    return@intercept
                }
                call.attributes.put(ADMITTED_BASE, admission.base)
                call.attributes.put(ADMITTED_PATH, admission.path)
            }
        }
    }
    routing {
        get("/") {
            call.respondText("This is Receptor on your phone.\nTo connect an app, add this address to it:\n${call.admittedBase}${RoutePaths.MCP}\n")
        }

        route(RoutePaths.MCP) {
            post { handleMcp(call.httpConfig, call.admittedBase) }
            get { methodNotAllowed() }
            delete { methodNotAllowed() }
        }

        Discovery.entries.forEach { document ->
            document.paths.forEach { path -> get(path) { call.respondJson(200, document.build(call.admittedBase)) } }
        }

        oauthRoutes()

        fileRoutes(ApplicationCall::toExchange) { httpConfig.files }
    }
}

private suspend fun PipelineContext<Unit, PipelineCall>.proceedWithTrace(history: History) {
    val trace = requestTrace(history, null, call.request.path())
    if (trace == null) proceed() else withContext(trace) {
        call.attributes.put(HISTORY_TRACE, trace)
        try {
            proceed()
            trace.end()
        } catch (cancelled: CancellationException) {
            trace.cancel()
            throw cancelled
        } catch (failure: Throwable) {
            trace.end(HistoryEvent.Outcome.FAILED)
            throw failure
        }
    }
}

private suspend fun io.ktor.server.routing.RoutingContext.handleMcp(config: HttpConfig, base: String) {
    val path = call.admittedPath
    answerMcp(config.mcp, config.authority, base, KtorHttpExchange(call, config.keepAliveMs)) { config.onTraffic(path) }
}

private suspend fun io.ktor.server.routing.RoutingContext.methodNotAllowed() {
    call.response.header(HttpHeaders.Allow, "POST")
    call.respondText(MCP_IN_BROWSER_TEXT, status = HttpStatusCode.MethodNotAllowed)
}

internal enum class Discovery(val paths: List<String>, val build: (String) -> JsonObject) {
    RESOURCE(listOf("/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/mcp"), ::protectedResource),
    ISSUER(listOf("/.well-known/oauth-authorization-server", "/.well-known/oauth-authorization-server/mcp", "/.well-known/openid-configuration"), ::authServerMetadata),
}

private fun protectedResource(base: String): JsonObject {
    return buildJsonObject {
        put("resource", "$base/mcp")
        put("authorization_servers", JsonArray(listOf(JsonPrimitive(base))))
        put("bearer_methods_supported", JsonArray(listOf(JsonPrimitive("header"))))
        put("resource_name", "Receptor")
    }
}

private fun authServerMetadata(base: String): JsonObject {
    fun arr(vararg v: String) = JsonArray(v.map(::JsonPrimitive))
    return buildJsonObject {
        put("issuer", base)
        put("authorization_endpoint", "$base/authorize")
        put("token_endpoint", "$base/token")
        put("registration_endpoint", "$base${RoutePaths.REGISTER}")
        put("response_types_supported", arr("code"))
        put("grant_types_supported", arr("authorization_code", "refresh_token"))
        put("code_challenge_methods_supported", arr("S256"))
        put("token_endpoint_auth_methods_supported", arr("none", "client_secret_post", "client_secret_basic"))
        put("client_id_metadata_document_supported", true)
        put("authorization_response_iss_parameter_supported", true)
    }
}

internal val PAUSED_REPLY = HttpReply.Json(503, buildJsonObject {
    put("error", "temporarily_unavailable")
    put("error_description", "Receptor is paused on the phone")
}, mapOf(HttpHeaders.RetryAfter to "60"))

private val HTTP_CONFIG = AttributeKey<HttpConfig>("receptor.httpConfig")

internal val ApplicationCall.httpConfig: HttpConfig get() = attributes[HTTP_CONFIG]

private val ADMITTED_BASE = AttributeKey<String>("receptor.admittedBase")

private val ADMITTED_PATH = AttributeKey<TrafficPath>("receptor.admittedPath")

internal const val MISDIRECTED_REQUEST = 421
private const val MCP_IN_BROWSER_TEXT = "This address is for your AI app, not a browser.\nTo connect the app to your phone, add this address to it.\n"

internal val ApplicationCall.admittedBase: String get() = attributes[ADMITTED_BASE]

private val ApplicationCall.admittedPath: TrafficPath get() = attributes[ADMITTED_PATH]

private fun ApplicationCall.parseOriginInput(): HttpOriginInput {
    val origin = request.origin
    val host = request.header(HttpHeaders.Host)
    return HttpOriginInput.parse(origin.remoteAddress, host ?: "${origin.serverHost}:${origin.serverPort}")
}

suspend fun ApplicationCall.respondJson(status: Int, body: JsonObject, noStore: Boolean = false) {
    if (noStore) NO_STORE_HEADERS.forEach { (name, value) -> response.header(name, value) }
    respondText(
        ReceptorJson.encodeToString(JsonObject.serializer(), body),
        ContentType.Application.Json,
        HttpStatusCode.fromValue(status),
    )
}

internal val NO_STORE_HEADERS = mapOf(HttpHeaders.CacheControl to "no-store", HttpHeaders.Pragma to "no-cache")

internal fun buildPage(
    status: Int,
    title: String,
    bodyHtml: String,
    refreshTo: String? = null,
    referrerPolicy: ReferrerPolicy = ReferrerPolicy.NO_REFERRER,
    contentSecurityPolicy: String = PAGE_CONTENT_SECURITY_POLICY,
): HttpReply.Text {
    val refresh = refreshTo?.let { "<meta http-equiv=\"refresh\" content=\"1;url=${esc(it)}\">" } ?: ""
    return HttpReply.Text(
        status,
        ContentType.Text.Html.withCharset(Charsets.UTF_8).toString(),
        """<!doctype html><html lang="en-GB"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">$refresh
<title>${esc(title)} · Receptor</title><style>$PAGE_STYLE</style></head>
<body><main class="card"><div class="brand">${PageTheme.RECEPTOR_MARK}<span>Receptor</span></div><h1>${esc(title)}</h1><p>$bodyHtml</p></main></body></html>""",
        mapOf(
            "Content-Security-Policy" to contentSecurityPolicy,
            "X-Frame-Options" to "DENY",
            "Referrer-Policy" to referrerPolicy.header,
        ),
    )
}

private const val PAGE_CONTENT_SECURITY_POLICY = "default-src 'none'; style-src 'unsafe-inline'"

private const val PAGE_STYLE =
    ":root{${PageTheme.LIGHT_TOKENS}}@media(prefers-color-scheme:dark){:root{${PageTheme.DARK_TOKENS}}}" +
        "*,*::before,*::after{box-sizing:border-box}html,body{margin:0;min-height:100%}" +
        "body{font:14px/20px ${PageTheme.FACE};color:var(--text);background:var(--bg);font-variant-numeric:tabular-nums;-webkit-font-smoothing:antialiased;min-height:100dvh;display:flex;flex-direction:column;align-items:center;padding:24px 16px}" +
        "button,input{font:inherit;color:inherit}" +
        ".card{width:100%;max-width:440px;margin:auto 0;background:var(--surface);border:1px solid var(--divider);border-radius:16px;padding:24px;overflow-wrap:anywhere}" +
        ".brand{display:flex;align-items:center;gap:8px;font-weight:500;font-size:15px;margin-bottom:18px}" +
        ".brand svg{width:22px;height:22px;flex:none}${PageTheme.MARK_STYLE}" +
        "h1{font-size:20px;line-height:26px;font-weight:500;margin:0 0 8px;letter-spacing:-0.01em}" +
        "p{margin:0 0 18px;color:var(--text2);font-size:14px;line-height:20px}p:last-child{margin-bottom:0}p:empty{display:none}b,strong{font-weight:500;color:var(--text)}" +
        ".match{color:var(--text);text-align:center;font-size:34px;line-height:40px;font-weight:500;letter-spacing:.14em}" +
        "form{display:flex;flex-direction:column;gap:16px;margin:0 0 18px}input[type=file]{max-width:100%;color:var(--text2)}" +
        "button{display:inline-flex;align-items:center;justify-content:center;width:100%;min-height:46px;padding:10px 20px;border-radius:999px;border:1px solid transparent;background:var(--ink);color:var(--on-ink);font-size:14px;font-weight:500;cursor:pointer;transition:opacity .15s,background-color .15s}" +
        "button:hover{opacity:.9}button:focus-visible{outline:2px solid var(--ink);outline-offset:2px}" +
        "@media(max-width:420px){body{padding:16px 12px}.card{padding:20px 16px}}"

fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

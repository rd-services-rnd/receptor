package receptor.server.direct

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.cio.Request
import io.ktor.http.cio.parseRequest
import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.InetSocketAddress
import io.ktor.network.sockets.ServerSocket
import io.ktor.network.sockets.Socket
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openReadChannel
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.availableForRead
import io.ktor.utils.io.discard
import io.ktor.utils.io.readByte
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Clock
import receptor.core.FailureRecorder
import receptor.core.audit.AuditRateLimit
import receptor.core.auth.AccessKey
import io.ktor.http.decodeURLQueryComponent
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.connection.PortNumber
import receptor.core.connection.PublicOrigin
import receptor.core.http.isTailnetAddress
import receptor.core.wire.TrafficPath
import receptor.server.http.ActiveCalls
import receptor.server.http.Discovery
import receptor.server.http.HttpConfig
import receptor.server.http.HttpReply
import receptor.server.http.LocalHttpServer
import receptor.server.http.MISDIRECTED_REQUEST
import receptor.server.http.NO_STORE_HEADERS
import receptor.server.http.PAUSED_REPLY
import receptor.server.http.RoutePaths
import receptor.server.http.answerAuthorize
import receptor.server.http.answerAuthorizeWait
import receptor.server.http.answerRegister
import receptor.server.http.answerToken
import receptor.server.mcp.answerMcp
import java.util.concurrent.ConcurrentHashMap

internal class PublicListener(
    private val findConfig: () -> HttpConfig?,
    val origin: PublicOrigin,
    parent: CoroutineScope,
    private val recordInputFailure: FailureRecorder,
    private val calls: ActiveCalls = ActiveCalls(),
    maxStrangers: Int = MAX_STRANGERS,
    private val headerTimeoutMs: Long = HEADER_TIMEOUT_MS,
    private val appLookups: AuditRateLimit = AuditRateLimit(MAX_APP_LOOKUPS, WINDOW_MS, Clock(System::currentTimeMillis)),
) : AutoCloseable {
    private val lifetime = SupervisorJob(parent.coroutineContext[Job])
    private val scope = CoroutineScope(Dispatchers.IO + lifetime)
    private val selector = SelectorManager(Dispatchers.IO)
    private val listeners = LinkedHashMap<String, ServerSocket>()
    private val connections = ConcurrentHashMap.newKeySet<Socket>()
    private val places = PublicPlaces(maxStrangers, MAX_AGENTS)

    fun bind(tailnet: String?, port: Int = PORT): Int = runBlocking {
        require(tailnet == null || isTailnetAddress(tailnet))
        val addresses = listOfNotNull(LocalHttpServer.LOOPBACK, tailnet)
        for (address in addresses - listeners.keys) {
            val listener = aSocket(selector).tcp().bind(address, port)
            listeners[address] = listener
            scope.launch { accept(listener) }
        }
        for (address in listeners.keys - addresses.toSet()) listeners.remove(address)?.close()
        (listeners.getValue(LocalHttpServer.LOOPBACK).localAddress as InetSocketAddress).port
    }

    override fun close() {
        lifetime.cancel()
        listeners.values.forEach { it.close() }
        connections.forEach { it.close() }
        selector.close()
    }

    private suspend fun accept(listener: ServerSocket) {
        while (scope.isActive) {
            val socket = recordInputFailure.catchAndRecordFailureRethrowingCancellation("Public accept failed") {
                listener.accept()
            }.getOrNull() ?: return
            val place = places.enter(socket::close)
            if (place == null) {
                socket.close()
                continue
            }
            connections.add(socket)
            scope.launch {
                recordInputFailure.catchAndRecordFailureRethrowingCancellation("Public request failed") {
                    serve(socket, place)
                }
            }.invokeOnCompletion {
                connections.remove(socket)
                socket.close()
                place.leave()
            }
        }
    }

    private suspend fun serve(socket: Socket, place: PublicPlaces.Place) {
        val input = socket.openReadChannel()
        val request = place.receive { withTimeoutOrNull(headerTimeoutMs) { readHead(input) } } ?: return
        try {
            val exchange = PublicExchange(request, input, socket.openWriteChannel(autoFlush = true), place)
            val config = findConfig()
            if (config == null) exchange.respond(PAUSED_REPLY) else answerAwake(config, request, exchange)
            if (exchange.isBodyUnread) place.receive {
                discardUntilQuiet { input.awaitContent().also { input.discard(input.availableForRead.toLong()) } }
            }
        } finally {
            request.release()
        }
    }

    private suspend fun answerAwake(config: HttpConfig, request: Request, exchange: PublicExchange) {
        config.busy.begin()
        try {
            calls.track { answer(config, request, exchange) }
        } finally {
            config.busy.end()
        }
    }

    private suspend fun answer(config: HttpConfig, request: Request, exchange: PublicExchange) {
        val headers = request.headers
        if (headers.getAll(HttpHeaders.Host).singleOrNull()?.toString() != origin.host) {
            return exchange.respond(HttpReply.Empty(MISDIRECTED_REQUEST))
        }
        val origins = headers.getAll(HttpHeaders.Origin).map { it.toString() }.toList()
        if (origins.isNotEmpty() && origins != listOf(origin.base)) return exchange.respond(HttpReply.Empty(403))
        if (headers.getAll(HttpHeaders.Authorization).count() > 1) return exchange.respond(HttpReply.Empty(400))
        if (AccessKey.appearsIn(request.uri.toString().decodeURLQueryComponent())) return exchange.respond(HttpReply.Empty(400))
        val path = request.uri.toString().substringBefore('?')
        val base = origin.base
        if (request.method == HttpMethod.Post && path == RoutePaths.MCP) {
            return answerMcp(config.mcp, config.authority, base, exchange) {
                exchange.moveToAgents()
                config.onTraffic(TrafficPath.PUBLIC)
            }
        }
        when (request.method) {
            HttpMethod.Get -> when (path) {
                RoutePaths.AUTHORIZE -> answerAuthorize(config.authority, { url -> lookUpApp(config, url) }, base, exchange)
                RoutePaths.AUTHORIZE_WAIT -> answerAuthorizeWait(config.authority, base, exchange)
                else -> {
                    val document = Discovery.entries.find { path in it.paths } ?: return exchange.respond(HttpReply.Empty(404))
                    val metadata = document.build(base)
                    val challenge = exchange.queryParameters()[AddressCheck.PARAM]
                    val key = config.addressCheckKey()
                    val reply = if (document == Discovery.RESOURCE && challenge != null && key != null) {
                        JsonObject(metadata + (AddressCheck.PARAM to JsonPrimitive(AddressCheck.proof(key, challenge))))
                    } else metadata
                    exchange.respond(HttpReply.Json(200, reply, NO_STORE_HEADERS))
                }
            }
            HttpMethod.Post -> when (path) {
                RoutePaths.REGISTER -> answerRegister(config, exchange)
                RoutePaths.TOKEN -> answerToken(config.authority, config.recordInputFailure, base, exchange)
                else -> exchange.respond(HttpReply.Empty(404))
            }
            else -> exchange.respond(HttpReply.Empty(405))
        }
    }

    private suspend fun lookUpApp(config: HttpConfig, url: String): JsonObject? {
        if (appLookups.admit()) return config.fetchClientMetadata(url)
        recordInputFailure("Public app lookups over the limit")
        return null
    }

    private suspend fun readHead(input: ByteReadChannel): Request? {
        val bytes = ByteArray(MAX_HEADER_BYTES)
        var ending = 0
        for (i in bytes.indices) {
            val byte = input.readByte()
            bytes[i] = byte
            ending = (ending shl 8) or (byte.toInt() and 0xff)
            if (ending == HEADER_END) return parseRequest(ByteReadChannel(bytes.copyOf(i + 1)))
        }
        return null
    }

    companion object {
        const val PORT = PortNumber.PUBLIC
        const val MAX_STRANGERS = 16
        const val MAX_AGENTS = 16
        const val HEADER_TIMEOUT_MS = 5_000L
        const val MAX_APP_LOOKUPS = 30
        const val WINDOW_MS = 60_000L
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val HEADER_END = 0x0d0a0d0a
    }
}

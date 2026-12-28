package receptor.server.direct

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.cio.Request
import io.ktor.http.cio.parseHttpBody
import io.ktor.http.parseQueryString
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.io.readByteArray
import kotlinx.serialization.json.JsonObject
import receptor.core.auth.SignInSource
import receptor.core.http.BodyLimit
import receptor.server.http.HttpExchange
import receptor.server.http.HttpReply
import receptor.server.http.ReceivedBody
import receptor.server.http.sendTo
import receptor.server.mcp.EVENT_STREAM_CACHE_CONTROL
import receptor.server.mcp.toEventStreamMessage

internal class PublicExchange(
    private val request: Request,
    private val input: ByteReadChannel,
    private val output: ByteWriteChannel,
    private val place: PublicPlaces.Place,
) : HttpExchange {
    var isBodyUnread = request.hasBody()
        private set

    fun moveToAgents() = place.moveToAgents()

    override fun source() = SignInSource.PUBLIC

    override fun header(name: String) = request.headers[name]?.toString()

    override fun queryParameters() = parseQueryString(request.uri.toString().substringAfter('?', ""))
        .entries().associate { it.key to it.value.first() }

    override suspend fun receiveBody(limit: BodyLimit): ReceivedBody =
        place.receive { withTimeout(if (place.isAgent) AGENT_BODY_TIMEOUT_MS else STRANGER_BODY_TIMEOUT_MS) { readBody(limit) } }

    private suspend fun readBody(limit: BodyLimit): ReceivedBody = coroutineScope {
        val lengths = request.headers.getAll(HttpHeaders.ContentLength).toList()
        val encodings = request.headers.getAll(HttpHeaders.TransferEncoding).toList()
        require(lengths.size + encodings.size <= 1)
        val length = lengths.singleOrNull()?.toString()?.toLong()?.also { require(it >= 0) }
        if (length != null && length > limit.maxBytes) return@coroutineScope ReceivedBody.TooLarge
        if (length == null && encodings.isEmpty()) return@coroutineScope ReceivedBody.Text("")
        require(encodings.isEmpty() || encodings.single().toString().equals("chunked", ignoreCase = true))
        val body = ByteChannel()
        val reader = launch {
            try {
                parseHttpBody(request.headers, SharedInput(input), body)
            } finally {
                body.flushAndClose()
            }
        }
        val bytes = body.readBuffer(limit.maxBytes + 1).readByteArray()
        if (bytes.size > limit.maxBytes) {
            reader.cancelAndJoin()
            body.cancel(null)
            return@coroutineScope ReceivedBody.TooLarge
        }
        require(length == null || bytes.size.toLong() == length)
        isBodyUnread = false
        ReceivedBody.Text(bytes.decodeToString())
    }

    override suspend fun respond(reply: HttpReply) = reply.sendTo { status, headers, body ->
        writeHead(status, headers + (HttpHeaders.ContentLength to body.toByteArray().size.toString()))
        send(body)
        output.flushAndClose()
    }

    override suspend fun respondEventStream(write: suspend (send: suspend (JsonObject) -> Unit) -> Unit) {
        writeHead(200, mapOf(HttpHeaders.ContentType to ContentType.Text.EventStream.toString(), HttpHeaders.CacheControl to EVENT_STREAM_CACHE_CONTROL))
        val lock = Mutex()
        write { json -> lock.withLock { send(toEventStreamMessage(json)) } }
        output.flushAndClose()
    }

    private suspend fun writeHead(status: Int, headers: Map<String, String>) {
        send(buildString {
            append("HTTP/1.1 ${HttpStatusCode.fromValue(status)}\r\nConnection: close\r\n")
            for ((key, value) in headers) {
                require('\r' !in value && '\n' !in value)
                append("$key: $value\r\n")
            }
            append("\r\n")
        })
    }

    private suspend fun send(text: String) = withTimeout(WRITE_TIMEOUT_MS) {
        output.writeStringUtf8(text)
        output.flush()
    }

    private fun Request.hasBody() =
        headers.getAll(HttpHeaders.TransferEncoding).any() || headers.getAll(HttpHeaders.ContentLength).any { it.toString() != "0" }

    companion object {
        const val AGENT_BODY_TIMEOUT_MS = 30_000L
        const val STRANGER_BODY_TIMEOUT_MS = 5_000L
        private const val WRITE_TIMEOUT_MS = 15_000L
    }
}

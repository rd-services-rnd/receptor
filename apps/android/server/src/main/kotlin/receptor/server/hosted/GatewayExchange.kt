package receptor.server.hosted

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.MultiPartData
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import receptor.core.gateway.GatewayInput
import receptor.core.gateway.GatewayReply
import receptor.core.gateway.ReplyCredit
import receptor.core.history.RequestTrace
import receptor.core.http.BodyLimit
import receptor.core.auth.SignInSource
import receptor.core.gateway.DeviceSet
import receptor.core.mcp.Principal
import receptor.core.wire.BrokerRequest
import receptor.server.broker.BrokerCalls
import receptor.server.files.Download
import receptor.server.files.FileExchange
import receptor.server.files.readMultipartFrom
import receptor.server.http.HttpReply
import receptor.server.http.ReceivedBody
import receptor.server.http.RoutePaths
import receptor.server.http.sendTo
import receptor.server.mcp.EVENT_STREAM_CACHE_CONTROL
import receptor.server.mcp.toEventStreamMessage

internal class GatewayExchange(
    private val request: GatewayInput.Request,
    private val credit: ReplyCredit,
    private val recordFailure: receptor.core.FailureRecorder,
    private val trace: RequestTrace? = null,
    private val send: suspend (GatewayFrame) -> Unit,
) : FileExchange {
    private val lock = Mutex()
    private var readReport: suspend () -> Boolean? = { null }

    suspend fun beginDeviceCall(principal: Principal, broker: BrokerCalls?) {
        val call = request.call as? DeviceSet.Call.Member ?: return
        val start = requireNotNull(broker).markSourceAndRead(BrokerRequest.GatewayReads(principal.grant, call.source, call.proof))
        readReport = {
            broker.markSourceAndRead(BrokerRequest.GatewayReads(principal.grant, null)).hasReadSince(start)
        }
    }

    @Volatile var hasStartedReply = false
        private set

    override fun header(name: String): String? = request.header(name)

    override fun queryParameters(): Map<String, String> = request.query

    override fun source(): SignInSource =
        if (request.method == "GET" && request.path == RoutePaths.AUTHORIZE) SignInSource.fromGateway(header(receptor.core.gateway.GatewayApproval.HEADER), recordFailure)
        else SignInSource.GATEWAY

    override val uploadLimitBytes: Long = BodyLimit.GATEWAY_UPLOAD.maxBytes

    override fun contentType(): ContentType = header(HttpHeaders.ContentType)?.let(::parseContentTypeOrAny) ?: ContentType.Any

    override fun declaredBodyBytes(): Long? = header(HttpHeaders.ContentLength)?.toLongOrNull()

    override suspend fun receiveMultipart(formFieldLimitBytes: Long): MultiPartData =
        readMultipartFrom(currentCoroutineContext().minusKey(Job), receiveRawBody(), header(HttpHeaders.ContentType).orEmpty(), request.body.sizeBytes, formFieldLimitBytes)

    override suspend fun receiveRawBody(): ByteReadChannel = ByteReadChannel(request.body.toBytes())

    override suspend fun receiveBody(limit: BodyLimit): ReceivedBody =
        if (request.body.sizeBytes > limit.maxBytes) ReceivedBody.TooLarge else ReceivedBody.Text(request.body.toText())

    override suspend fun respond(reply: HttpReply) = reply.sendTo(::sendWhole)

    override suspend fun respondEventStream(write: suspend (send: suspend (JsonObject) -> Unit) -> Unit) {
        trace?.reply(HttpStatusCode.OK.value)
        sendInReply { sendText(GatewayReply.buildHead(request.id, HttpStatusCode.OK.value, toFrameHeaders(EVENT_STREAM_HEADERS))) }
        write { json -> sendInReply { sendBodyText(toEventStreamMessage(json)) } }
        sendInReply { sendEnd() }
    }

    override suspend fun respondDownload(download: Download) {
        download.use {
            trace?.reply(HttpStatusCode.OK.value)
            val file = GatewayDownload(download)
            sendInReply { sendText(GatewayReply.buildHead(request.id, HttpStatusCode.OK.value, toFrameHeaders(file.headers))) }
            file.stream { bytes -> sendInReply { sendBodyBytes(bytes) } }
            sendInReply { sendEnd() }
        }
    }

    suspend fun respondFailed() {
        if (hasStartedReply) sendInReply { sendText(GatewayReply.buildEnd(request.id, isFailed = true)) }
        else sendWhole(HttpStatusCode.InternalServerError.value, mapOf(HttpHeaders.ContentType to TEXT), FAILED_TEXT)
    }

    private suspend fun sendWhole(status: Int, headers: Map<String, String>, body: String) = sendInReply {
        trace?.reply(status)
        sendText(GatewayReply.buildHead(request.id, status, toFrameHeaders(headers)))
        sendBodyText(body)
        sendEnd()
    }

    private suspend fun sendInReply(frames: suspend () -> Unit) = lock.withLock {
        hasStartedReply = true
        frames()
    }

    private suspend fun sendEnd() = sendText(GatewayReply.buildEnd(request.id, readUntrusted = readReport()))

    private suspend fun sendText(frame: String) = send(GatewayFrame.Text(frame))

    private suspend fun sendBodyText(body: String) {
        for (data in GatewayReply.splitIntoChunks(body)) {
            credit.takeText(data)
            sendText(GatewayReply.buildChunk(request.id, data))
        }
    }

    private suspend fun sendBodyBytes(bytes: ByteArray) {
        credit.take(bytes.size.toLong())
        send(GatewayFrame.Binary(GatewayReply.buildBinaryChunk(request.id, bytes)))
    }

    private fun toFrameHeaders(headers: Map<String, String>) = headers.mapKeys { it.key.lowercase() }

    private fun parseContentTypeOrAny(value: String): ContentType = runCatching { ContentType.parse(value) }.getOrDefault(ContentType.Any)

    private companion object {
        val TEXT = ContentType.Text.Plain.toString()
        val EVENT_STREAM_HEADERS = mapOf(HttpHeaders.ContentType to ContentType.Text.EventStream.toString(), HttpHeaders.CacheControl to EVENT_STREAM_CACHE_CONTROL)
        const val FAILED_TEXT = "Receptor couldn't answer this request"
    }
}

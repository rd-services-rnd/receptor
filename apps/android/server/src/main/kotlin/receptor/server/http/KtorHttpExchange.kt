package receptor.server.http

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.MultiPartData
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import receptor.core.http.BodyLimit
import receptor.core.auth.SignInSource
import receptor.server.files.Download
import receptor.server.files.FileExchange
import receptor.server.files.zip
import receptor.server.mcp.EVENT_STREAM_CACHE_CONTROL
import receptor.server.mcp.toEventStreamMessage

internal const val DEFAULT_KEEP_ALIVE_MS = 15_000L

internal class KtorHttpExchange(private val call: ApplicationCall, private val keepAliveMs: Long = DEFAULT_KEEP_ALIVE_MS) : FileExchange {
    override fun header(name: String): String? = call.request.header(name)

    override fun queryParameters(): Map<String, String> =
        call.request.queryParameters.entries().associate { it.key to it.value.first() }

    override fun source(): SignInSource = SignInSource.ofPeer(call.request.local.remoteAddress)

    override suspend fun receiveBody(limit: BodyLimit): ReceivedBody = call.receiveTextWithin(limit)

    override val uploadLimitBytes: Long? = null

    override fun contentType(): ContentType = call.request.contentType()

    override fun declaredBodyBytes(): Long? = call.request.contentLength()

    override suspend fun receiveMultipart(formFieldLimitBytes: Long): MultiPartData = call.receiveMultipart(formFieldLimit = formFieldLimitBytes)

    override suspend fun receiveRawBody(): ByteReadChannel = call.receiveChannel()

    override suspend fun respond(reply: HttpReply) = call.respondHttpReply(reply)

    override suspend fun respondDownload(download: Download) {
        val closeUnlessStreamed = call.coroutineContext.job.invokeOnCompletion { download.close() }
        call.response.header(HttpHeaders.ContentDisposition, download.buildDisposition())
        when (download) {
            is Download.WholeFile -> call.respondFile(download.file)
            is Download.ZippedFolder -> call.respondOutputStream(download.contentType) { zip(download.folder, this) }
            is Download.SandboxFile -> call.respondOutputStream(download.contentType, contentLength = download.opened.sizeBytes) {
                closeUnlessStreamed.dispose()
                download.use { download.opened.input.copyTo(this) }
            }
        }
    }

    override suspend fun respondEventStream(write: suspend (send: suspend (JsonObject) -> Unit) -> Unit) {
        call.response.header(HttpHeaders.CacheControl, EVENT_STREAM_CACHE_CONTROL)
        call.response.header("X-Accel-Buffering", "no")
        call.respondBytesWriter(contentType = ContentType.Text.EventStream) {
            val lock = Mutex()
            suspend fun send(json: JsonObject) = lock.withLock {
                writeStringUtf8(toEventStreamMessage(json))
                flush()
            }
            coroutineScope {
                val keepAlive = launch {
                    while (true) {
                        delay(keepAliveMs)
                        lock.withLock { writeStringUtf8(":\n\n"); flush() }
                    }
                }
                try {
                    write(::send)
                } finally {
                    keepAlive.cancel()
                }
            }
        }
    }
}

internal suspend fun ApplicationCall.respondHttpReply(reply: HttpReply) {
    when (reply) {
        is HttpReply.Json -> {
            reply.headers.forEach { (name, value) -> response.header(name, value) }
            respondJson(reply.status, reply.body)
        }
        is HttpReply.Text -> {
            reply.headers.forEach { (name, value) -> response.header(name, value) }
            respondText(reply.body, ContentType.parse(reply.contentType), HttpStatusCode.fromValue(reply.status))
        }
        is HttpReply.Redirect -> {
            reply.headers.forEach { (name, value) -> response.header(name, value) }
            respondRedirect(reply.location, permanent = false)
        }
        is HttpReply.Empty -> respondText("", status = HttpStatusCode.fromValue(reply.status))
        HttpReply.TooLarge -> respondTooLarge()
    }
}

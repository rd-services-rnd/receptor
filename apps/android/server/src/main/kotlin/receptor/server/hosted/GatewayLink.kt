package receptor.server.hosted

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import receptor.core.FailureRecorder
import receptor.core.history.HistoryEvent
import receptor.core.history.RequestTrace
import receptor.core.audit.ActivityPage
import receptor.core.audit.ActivityPageRequest
import receptor.core.connection.ConnectionHealthPage
import receptor.core.remote.NarrowResult
import receptor.core.wire.BrokerRequest
import receptor.core.gateway.GatewayInput
import receptor.core.gateway.GatewayUsageLimit
import receptor.core.gateway.ReplyCredit
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.runOrLetRecorderHandleFailure
import receptor.server.files.FileLinkMatch
import receptor.server.files.FileLinkPath
import receptor.server.files.FileLinkRoute
import receptor.server.files.FileLinks
import receptor.server.files.answerShare
import receptor.server.files.answerUpload
import receptor.server.files.answerUploadPage
import receptor.server.http.HttpConfig
import receptor.server.http.requestTrace
import receptor.server.http.HttpReply
import receptor.server.http.answerActivity
import receptor.server.http.answerAuthorize
import receptor.server.http.answerAuthorizeWait
import receptor.server.http.answerHealth
import receptor.server.http.answerNarrow
import receptor.server.http.answerToken
import receptor.server.mcp.answerMcp
import java.util.concurrent.ConcurrentHashMap

class GatewayLink(
    private val config: HttpConfig,
    private val base: String,
    private val scope: CoroutineScope,
    private val reportUsageLimit: suspend (GatewayUsageLimit) -> Unit,
    private val readActivityPage: suspend (ActivityPageRequest) -> ActivityPage,
    private val readConnectionHealth: suspend () -> ConnectionHealthPage,
    private val applyNarrowing: suspend (BrokerRequest.Narrow) -> NarrowResult,
    private val recordFailure: FailureRecorder,
) {
    internal val history get() = config.history
    private val running = ConcurrentHashMap<String, RunningRequest>()
    private val awaitingBody = ConcurrentHashMap<String, PendingBody>()

    suspend fun supportsNamedApprovals() = config.deviceSetBroker?.supportsNamedApprovals() == true

    suspend fun supportsDeviceSets() = config.deviceSetBroker?.supportsDeviceSets() == true

    fun holdUntilBody(awaiting: GatewayInput.AwaitsBody, send: suspend (GatewayFrame) -> Unit) {
        val id = awaiting.head.id
        if (awaitingBody.size >= MAX_AWAITING_BODIES) return refuse(id, send, "Gateway requests awaiting a body are full")
        val trace = requestTrace(history, id, awaiting.head.path)
        if (awaitingBody.putIfAbsent(id, PendingBody(awaiting, trace)) == null) return
        trace?.end(HistoryEvent.Outcome.FAILED)
        awaitingBody.remove(id)?.trace?.end(HistoryEvent.Outcome.FAILED)
        refuse(id, send, "Gateway request id reused")
    }

    fun startWithBody(body: GatewayInput.Body, phone: EnrolledPhone, send: suspend (GatewayFrame) -> Unit) {
        val awaiting = awaitingBody.remove(body.id) ?: return refuse(body.id, send, "Gateway body arrived for no request")
        val request = awaiting.input.complete(body)
        if (request == null) {
            awaiting.trace?.end(HistoryEvent.Outcome.FAILED)
            return refuse(body.id, send, "Gateway body didn't match its request")
        }
        startWithinLimits(request, phone, send, awaiting.trace)
    }

    private fun refuse(id: String, send: suspend (GatewayFrame) -> Unit, failure: String) {
        recordFailure(failure)
        scope.launch { recordFailure.catchAndRecordFailureRethrowingCancellation("Gateway refusal reply failed") { GatewayRefusal.buildFrames(id).forEach { send(it) } } }
    }

    fun start(request: GatewayInput.Request, phone: EnrolledPhone, send: suspend (GatewayFrame) -> Unit) {
        startWithinLimits(request, phone, send, requestTrace(history, request.id, request.path))
    }

    private fun startWithinLimits(request: GatewayInput.Request, phone: EnrolledPhone, send: suspend (GatewayFrame) -> Unit, trace: RequestTrace?) {
        val isFileLink = FileLinkPath.find(request.method, request.path) != null
        if (isFileLink && running.values.count { it.isFileLink } >= MAX_RUNNING_FILE_LINKS) {
            trace?.end(HistoryEvent.Outcome.FAILED)
            return refuse(request.id, send, "Gateway file link requests are full")
        }
        start(request, phone, send, trace, isFileLink)
    }

    private fun start(request: GatewayInput.Request, phone: EnrolledPhone, send: suspend (GatewayFrame) -> Unit, trace: RequestTrace?, isFileLink: Boolean) {
        val credit = ReplyCredit()
        val exchange = GatewayExchange(request, credit, recordFailure, trace, send)
        val job = scope.launch(trace ?: EmptyCoroutineContext, start = CoroutineStart.LAZY) {
            try {
                answer(request, phone, exchange)
                trace?.end()
            } catch (c: CancellationException) {
                trace?.cancel()
                throw c
            } catch (_: Throwable) {
                recordFailure("Gateway request failed")
                recordFailure.runOrLetRecorderHandleFailure("Gateway failure reply failed") { exchange.respondFailed() }
                trace?.end(HistoryEvent.Outcome.FAILED)
            }
        }
        val entry = RunningRequest(job, credit, trace, isFileLink)
        if (running.putIfAbsent(request.id, entry) != null) {
            recordFailure("Gateway request id reused")
            trace?.end(HistoryEvent.Outcome.FAILED)
            job.cancel()
            return
        }
        config.busy.begin()
        job.invokeOnCompletion {
            running.remove(request.id, entry)
            config.busy.end()
        }
        job.start()
    }

    fun grantCredit(id: String, bytes: Long) {
        running[id]?.credit?.grant(bytes)
    }

    private suspend fun answer(request: GatewayInput.Request, phone: EnrolledPhone, exchange: GatewayExchange) {
        if (receptor.core.auth.AccessKey.appearsIn(request.query)) return exchange.respond(HttpReply.Empty(400))
        val fileLink = FileLinkPath.find(request.method, request.path)
        val files = config.files
        if (fileLink != null && files != null) return answerFileLink(files, fileLink, request, exchange)
        when (GatewayPath.find(request.method, request.path)) {
            GatewayPath.MCP -> answerMcp(config.mcp, config.authority, base, exchange, onSignedInCall = { principal ->
                exchange.beginDeviceCall(principal, config.deviceSetBroker)
            })
            GatewayPath.AUTHORIZE -> answerAuthorize(config.authority, config.fetchClientMetadata, base, exchange)
            GatewayPath.AUTHORIZE_WAIT -> answerAuthorizeWait(config.authority, base, exchange)
            GatewayPath.TOKEN -> answerToken(config.authority, config.recordInputFailure, base, exchange)
            GatewayPath.ACTIVITY -> answerActivity(readActivityPage, config.recordInputFailure, exchange)
            GatewayPath.HEALTH -> answerHealth(readConnectionHealth, config.recordInputFailure, exchange)
            GatewayPath.NARROW -> answerNarrow(applyNarrowing, phone, config.recordInputFailure, exchange)
            null -> exchange.respond(HttpReply.Text(HttpStatusCode.NotFound.value, ContentType.Text.Plain.toString(), NOT_FOUND_TEXT))
        }
    }

    private suspend fun answerFileLink(files: FileLinks, link: FileLinkMatch, request: GatewayInput.Request, exchange: GatewayExchange) {
        when (link.route) {
            FileLinkRoute.DOWNLOAD -> answerShare(files, link.token, exchange)
            FileLinkRoute.UPLOAD_PAGE -> answerUploadPage(files, link.token, exchange)
            FileLinkRoute.UPLOAD_POST, FileLinkRoute.UPLOAD_PUT ->
                if (request.body.sizeBytes > exchange.uploadLimitBytes) exchange.respond(HttpReply.TooLarge) else answerUpload(files, link.token, link.name, exchange)
        }
    }

    fun startUsageLimitReport(limit: GatewayUsageLimit) {
        scope.launch { recordFailure.catchAndRecordFailureRethrowingCancellation("Gateway usage line report failed") { reportUsageLimit(limit) } }
    }

    fun cancel(id: String) {
        awaitingBody.remove(id)?.trace?.cancel()
        running.remove(id)?.let {
            it.trace?.cancel()
            it.job.cancel()
        }
    }

    fun cancelAll() {
        awaitingBody.values.forEach { it.trace?.end(HistoryEvent.Outcome.UNREACHABLE) }
        awaitingBody.clear()
        running.keys.forEach { id ->
            val entry = running.remove(id) ?: return@forEach
            entry.trace?.end(HistoryEvent.Outcome.UNREACHABLE)
            entry.job.cancel()
        }
    }

    private class PendingBody(val input: GatewayInput.AwaitsBody, val trace: RequestTrace?)
    private class RunningRequest(val job: Job, val credit: ReplyCredit, val trace: RequestTrace?, val isFileLink: Boolean)

    companion object {
        const val MAX_RUNNING_FILE_LINKS = 8
        private const val NOT_FOUND_TEXT = "Not found"
        private const val MAX_AWAITING_BODIES = 16
    }
}

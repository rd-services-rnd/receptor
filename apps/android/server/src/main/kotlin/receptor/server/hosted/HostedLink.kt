package receptor.server.hosted

import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayInput
import receptor.core.history.HistoryEvent
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayRoute
import receptor.core.gateway.HostedEnrolment
import receptor.core.gateway.HostedEnrolmentStore
import receptor.core.wire.HostedGiveUpReport
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSocketException
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.catchAndRecordFailure
import receptor.core.connection.NetworkSignal
import receptor.core.gateway.DeviceSet
import receptor.core.gateway.PhoneSocketHeaders
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

private const val LINK_PING_INTERVAL_MS = 4 * 60_000L

class HostedLink(
    control: String,
    private val pass: HostedEnrolPass,
    private val store: HostedEnrolmentStore,
    private val gateway: GatewayLink,
    private val scope: CoroutineScope,
    private val recordFailure: receptor.core.FailureRecorder,
    internal val client: HttpClient = defaultClient(),
    private val networkSignals: Flow<NetworkSignal> = emptyFlow(),
    private val initialBackoffMs: Long = INITIAL_BACKOFF_MS,
    private val maxBackoffMs: Long = MAX_BACKOFF_MS,
    private val socketHeaders: PhoneSocketHeaders = PhoneSocketHeaders(null, null),
) {
    val control: String = control.trim().removePrefix("https://").trimEnd('/')
    internal val base = controlBase(this.control)

    sealed class State {
        object Off : State()
        object Connecting : State()
        data class Asleep(val host: String, val isLinked: Boolean) : State()
        data class Failed(val message: String) : State()
        object GivenUp : State()
    }

    @Volatile private var activeSocket: WebSocketSession? = null

    suspend fun sendConnectionEnded(ref: receptor.core.remote.ConnectionRef): Boolean {
        val socket = activeSocket ?: return false
        socket.send(Frame.Text(receptor.core.gateway.GatewayReply.buildConnectionEnded(ref)))
        socket.flush()
        return true
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state

    private val _route = MutableStateFlow<GatewayRoute?>(null)
    val route: StateFlow<GatewayRoute?> = _route

    private val _readyConnections = MutableStateFlow<Set<receptor.core.remote.ConnectionRef>?>(null)
    val readyConnections: StateFlow<Set<receptor.core.remote.ConnectionRef>?> = _readyConnections

    fun forgetReported(ready: Set<receptor.core.remote.ConnectionRef>) = _readyConnections.update { it?.minus(ready) }

    val host: String? get() = if (ready) findEnrolment()?.host else null

    internal fun findEnrolment(): HostedEnrolment? = store.load()?.takeIf { it.control == control }

    @Volatile private var ready = false

    @Volatile private var isLinked = true

    @Volatile var account: GatewayAccount? = null
        private set

    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            val missedSignal = AtomicBoolean(false)
            val signals = Channel<NetworkSignal>(Channel.UNLIMITED) { if (it != NetworkSignal.NONE) missedSignal.set(true) }
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                networkSignals.collect { if (it != NetworkSignal.NONE) signals.trySend(it) }
            }
            try {
                runLoop(signals, missedSignal)
            } finally {
                collector.cancel()
                signals.close()
            }
        }
    }

    private suspend fun runLoop(signals: Channel<NetworkSignal>, missedSignal: AtomicBoolean) {
        var backoffMs = initialBackoffMs
        while (currentCoroutineContext().isActive) {
            drainSignals(signals)
            missedSignal.set(false)
            val isConnected = AtomicBoolean(false)
            val retryOnFailure = AtomicBoolean(false)
            val cancelledForReconnect = AtomicBoolean(false)
            try {
                val stored = findEnrolment()
                if (stored == null && pass == HostedEnrolPass.None) {
                    _state.value = State.Off
                    return
                }
                val e = stored ?: enrol().also { store.save(it) }
                var isDeletedByRelay = false
                coroutineScope {
                    val sessionJob = launch {
                        ready = true
                        _state.value = State.Connecting
                        val supportsDeviceSets = gateway.supportsDeviceSets()
                        val named = supportsDeviceSets && gateway.supportsNamedApprovals()
                        client.webSocket(urlString = base.replaceFirst("http", "ws") + "/v1/phone", request = {
                            header(HttpHeaders.Authorization, bearer(e))
                            if (named) header(receptor.core.gateway.GatewayApproval.HEADER, DeviceSet.VERSION)
                            if (supportsDeviceSets) header(DeviceSet.SUPPORT, DeviceSet.VERSION)
                            for ((name, value) in socketHeaders.toPairs()) header(name, value)
                        }) {
                            backoffMs = initialBackoffMs
                            isConnected.set(true)
                            retryOnFailure.set(false)
                            val lastedMs = gateway.history.startTimer()
                            val date = call.response.headers[HttpHeaders.Date]
                            val relayMs = date?.let {
                                recordFailure.catchAndRecordFailure("Unreadable relay date") {
                                    ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                                }.getOrNull()
                            }
                            gateway.history.record { now -> HistoryEvent.SocketOpened(now, relayMs?.minus(now)) }
                            var reason = HistoryEvent.Reason.FAILED
                            var code: Short? = null
                            activeSocket = this
                            _state.value = State.Asleep(e.host, isLinked)
                            val phone = EnrolledPhone.parse(e.id, recordFailure)
                            try {
                                val close = receiveUntilClosed(
                                    receive = {
                                        for (frame in incoming) when (frame) {
                                            is Frame.Text -> handleInput(this, GatewayInput.parse(frame.readText(), recordFailure), phone)
                                            is Frame.Binary -> handleInput(this, GatewayInput.parseBinary(frame.readBytes(), recordFailure), phone)
                                            else -> Unit
                                        }
                                    },
                                    detach = {
                                        activeSocket = null
                                        gateway.cancelAll()
                                        _route.value = null
                                    },
                                    reason = { closeReason.await() },
                                )
                                code = close?.code
                                isDeletedByRelay = code == RELAY_DELETED_CLOSE
                                reason = when {
                                    isDeletedByRelay -> HistoryEvent.Reason.SIGNED_OUT
                                    code == REPLACED_CLOSE && close?.message == "replaced" -> HistoryEvent.Reason.REPLACED
                                    else -> HistoryEvent.Reason.RELAY_CLOSED
                                }
                            } catch (cancelled: CancellationException) {
                                reason = if (cancelledForReconnect.get()) HistoryEvent.Reason.NETWORK_LOST else HistoryEvent.Reason.STOPPED
                                throw cancelled
                            } finally {
                                gateway.history.record { HistoryEvent.SocketClosed(it, reason, code?.toInt(), lastedMs()) }
                            }
                        }
                    }
                    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                        for (signal in signals) {
                            when (signal) {
                                NetworkSignal.NONE -> Unit
                                NetworkSignal.RETRY -> if (!isConnected.get()) retryOnFailure.set(true)
                                NetworkSignal.RECONNECT -> {
                                    cancelledForReconnect.set(true)
                                    sessionJob.cancel()
                                    break
                                }
                            }
                        }
                    }
                    sessionJob.join()
                    watcher.cancel()
                }
                if (isDeletedByRelay) {
                    forgetAddressDeletedElsewhere()
                    return
                }
                if (cancelledForReconnect.get()) {
                    backoffMs = initialBackoffMs
                    continue
                }
                _state.value = State.Failed(CLOSED_BY_SERVERS)
            } catch (c: CancellationException) {
                throw c
            } catch (refused: HostedEnrolmentReply.SignInRefused) {
                recordFailure("Hosted enrolment sign-in refused")
                _state.value = State.Failed(HostedEnrolmentReply.SIGN_IN_AGAIN)
                return
            } catch (ex: Exception) {
                recordFailure("Hosted connection failed")
                if (isUnauthorisedHandshake(ex)) {
                    forgetAddressDeletedElsewhere()
                    return
                }
                _state.value = State.Failed(HostedFailureText.describe(ex))
            }
            if (cancelledForReconnect.get() || retryOnFailure.get() || missedSignal.getAndSet(false) || drainSignals(signals)) {
                backoffMs = initialBackoffMs
                continue
            }
            val wokeBySignal = awaitBackoffOrSignal(backoffMs, signals)
            backoffMs = if (wokeBySignal) initialBackoffMs else (backoffMs * 2).coerceAtMost(maxBackoffMs)
        }
    }

    private fun isUnauthorisedHandshake(ex: Exception): Boolean =
        ex is WebSocketException && ex.message?.endsWith(HttpStatusCode.Unauthorized.value.toString()) == true

    private fun drainSignals(signals: Channel<NetworkSignal>): Boolean {
        var hadSignal = false
        while (true) {
            val result = signals.tryReceive()
            if (!result.isSuccess) return hadSignal
            if (result.getOrNull() != NetworkSignal.NONE) hadSignal = true
        }
    }

    private suspend fun awaitBackoffOrSignal(backoffMs: Long, signals: Channel<NetworkSignal>): Boolean =
        withTimeoutOrNull(backoffMs) {
            while (signals.receive() == NetworkSignal.NONE) {}
            true
        } ?: false

    fun stop() {
        job?.cancel()
        job = null
        _route.value = null
        _state.value = State.Off
    }

    suspend fun giveUp(request: String?) {
        stop()
        val e = findEnrolment()
        val ok = if (e == null) saveNoEnrolmentGiveUp(store, request) else giveUpEnrolment(e, store, request, { base }, client, recordFailure)
        _state.value = if (ok) State.GivenUp else State.Failed(GIVE_UP_FAILED)
    }

    suspend fun createLinkCode(): GatewayLinkCode {
        val e = findEnrolment()
        if (e == null) {
            recordFailure("Gateway link code asked before enrolment")
            return GatewayLinkCode.Failed
        }
        return try {
            val res = client.post(base + GatewayLinkCode.PATH) { header(HttpHeaders.Authorization, bearer(e)) }
            GatewayLinkCode.parseReply(res.status.value, res.bodyAsText()).also {
                if (it == GatewayLinkCode.Failed) recordFailure("Gateway link code reply unusable")
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            recordFailure("Gateway link code request failed")
            GatewayLinkCode.Failed
        }
    }

    private fun forgetAddressDeletedElsewhere() {
        store.forgetEnrolment(HostedGiveUpReport(System.currentTimeMillis(), null, HostedGiveUpReport.Result.DONE))
        _state.value = State.GivenUp
    }

    internal fun bearer(e: HostedEnrolment) = Companion.bearer(e)

    private suspend fun enrol(): HostedEnrolment {
        val signIn = pass as? HostedEnrolPass.SignIn ?: error("Enrolment without a sign-in")
        val res = client.post("$base/v1/enrol") {
            contentType(ContentType.Application.Json)
            setBody(signIn.toEnrolFields().toString())
        }
        return HostedEnrolmentReply.parse(res.status.value, res.bodyAsText(), control)
    }

    private fun handleInput(ws: WebSocketSession, input: GatewayInput, phone: EnrolledPhone) {
        val send: suspend (GatewayFrame) -> Unit = { ws.send(it.toWebSocketFrame()) }
        when (input) {
            GatewayInput.Ignored, GatewayInput.Invalid -> Unit
            is GatewayInput.ConnectionReady -> _readyConnections.update { it.orEmpty() + input.ref }
            is GatewayInput.Request -> gateway.start(input, phone, send)
            is GatewayInput.AwaitsBody -> gateway.holdUntilBody(input, send)
            is GatewayInput.Body -> gateway.startWithBody(input, phone, send)
            is GatewayInput.Cancel -> gateway.cancel(input.id)
            is GatewayInput.Credit -> gateway.grantCredit(input.id, input.bytes)
            is GatewayInput.UsageLimit -> gateway.startUsageLimitReport(input.limit)
            is GatewayInput.Route -> {
                _readyConnections.update { if (input.reportsReady) it.orEmpty() else null }
                _route.value = input.route
            }
            is GatewayInput.Owner -> {
                isLinked = input.isLinked
                account = if (input.isLinked) input.account ?: account else null
                _state.update { if (it is State.Asleep) it.copy(isLinked = input.isLinked) else it }
            }
        }
    }

    private fun GatewayFrame.toWebSocketFrame(): Frame = when (this) {
        is GatewayFrame.Text -> Frame.Text(text)
        is GatewayFrame.Binary -> Frame.Binary(true, bytes)
    }

    companion object {
        const val REPLACED_CLOSE: Short = 4000
        const val RELAY_DELETED_CLOSE: Short = 4002
        const val INITIAL_BACKOFF_MS: Long = 2_000L
        const val MAX_BACKOFF_MS: Long = 5 * 60_000L

        fun bearer(e: HostedEnrolment) = "Bearer ${e.id}.${e.secret}"

        private fun controlBase(control: String): String {
            val cleaned = control.trim().removePrefix("https://").trimEnd('/')
            return if ("://" in cleaned) cleaned else "https://$cleaned"
        }

        private fun saveNoEnrolmentGiveUp(store: HostedEnrolmentStore, request: String?): Boolean {
            store.saveGiveUp(HostedGiveUpReport(System.currentTimeMillis(), request, HostedGiveUpReport.Result.DONE))
            return true
        }

        private suspend fun giveUpEnrolment(
            enrolment: HostedEnrolment,
            store: HostedEnrolmentStore,
            request: String?,
            baseFor: (HostedEnrolment) -> String,
            client: HttpClient,
            recordFailure: receptor.core.FailureRecorder,
        ): Boolean {
            val status = runCatching {
                client.delete("${baseFor(enrolment)}/v1/phone") { header(HttpHeaders.Authorization, bearer(enrolment)) }.status
            }.onFailure { recordFailure("Hosted address give-up failed") }.getOrNull()
            return if (status == HttpStatusCode.NoContent || status == HttpStatusCode.Unauthorized) {
                store.forgetEnrolment(HostedGiveUpReport(System.currentTimeMillis(), request, HostedGiveUpReport.Result.DONE))
                true
            } else {
                store.saveGiveUp(HostedGiveUpReport(System.currentTimeMillis(), request, HostedGiveUpReport.Result.FAILED))
                false
            }
        }

        suspend fun giveUpWithoutLink(
            store: HostedEnrolmentStore,
            request: String?,
            recordFailure: receptor.core.FailureRecorder,
            client: HttpClient? = null,
        ): Boolean {
            val enrolment = store.load() ?: return saveNoEnrolmentGiveUp(store, request)
            return if (client != null) {
                giveUpEnrolment(enrolment, store, request, { controlBase(it.control) }, client, recordFailure)
            } else {
                defaultClient().use { http ->
                    giveUpEnrolment(enrolment, store, request, { controlBase(it.control) }, http, recordFailure)
                }
            }
        }

        fun acknowledgeGiveUp(store: HostedEnrolmentStore, seenAtMs: Long?) {
            if (store.loadGiveUp()?.isSeenBy(seenAtMs) == true) store.deleteGiveUp()
        }
        const val GIVE_UP_FAILED = "Couldn't reach Receptor's servers to remove this phone. Try again."
        const val CLOSED_BY_SERVERS = "Receptor's servers closed the connection"

        fun defaultClient() = HttpClient(CIO) {
            install(HttpTimeout)
            install(WebSockets) { pingIntervalMillis = LINK_PING_INTERVAL_MS }
            expectSuccess = false
        }
    }
}

internal suspend fun <T> receiveUntilClosed(receive: suspend () -> Unit, detach: () -> Unit, reason: suspend () -> T): T {
    try {
        receive()
    } finally {
        detach()
    }
    return reason()
}

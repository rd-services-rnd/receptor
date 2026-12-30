package receptor.server.http

import receptor.core.wire.ConnectionReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.connection.NetworkSignal
import receptor.core.connection.RuntimeFailure
import receptor.core.connection.RuntimeFault
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.HostedEnrolmentStore
import receptor.core.gateway.PhoneSocketHeaders
import receptor.core.wire.BrokerMethod
import receptor.core.wire.FrontHomesReply
import receptor.core.wire.HostedGiveUpReport
import receptor.core.wire.RuntimeHeartbeat
import receptor.shell.FrontHomes
import receptor.server.broker.BrokerCalls
import receptor.server.broker.BrokerTransport
import receptor.server.broker.TriggerRunner
import receptor.server.direct.HostStatus
import receptor.server.hosted.AgentPhonesClient
import receptor.server.hosted.HostedLink
import receptor.server.hosted.HostedSettings
import receptor.server.hosted.PublicAddressStarter
import receptor.server.mcp.Sandboxes
import receptor.server.update.UpdateFeedWatch

class ConnectionServer(
    private val scope: CoroutineScope,
    private val transport: BrokerTransport,
    private val brokerCalls: BrokerCalls,
    private val frontHomes: FrontHomes,
    private val sandboxes: Sandboxes,
    private val status: MutableStateFlow<HostStatus>,
    private val hostedStore: HostedEnrolmentStore,
    private val readHostedSettings: () -> HostedSettings,
    private val syncAccess: () -> HostAccess,
    private val buildHeartbeat: (hosted: HostedLink?, hostedBase: String?) -> JsonObject,
    private val localServer: LocalHttpServer,
    private val updates: UpdateFeedWatch,
    private val networkSignals: () -> Flow<NetworkSignal>,
    private val socketHeaders: () -> PhoneSocketHeaders,
    private val onClosed: () -> Unit,
    private val recordFailure: FailureRecorder,
    private val recordEvent: (String) -> Unit,
) {
    private val jobs = java.util.concurrent.CopyOnWriteArrayList<Job>()
    private val publicAddress = PublicAddressStarter(
        readSettings = readHostedSettings,
        store = hostedStore,
        brokerCalls = brokerCalls,
        updates = updates,
        scope = scope,
        networkSignals = networkSignals,
        socketHeaders = socketHeaders,
        recordFailure = recordFailure,
        onHostedLinkStarting = { link -> jobs += launchHeartbeatPerHostedChangeWithoutCancellingTheLast(link) },
    )

    val hosted: HostedLink? get() = publicAddress.hosted
    val hostedBase: String? get() = publicAddress.gatewayBase.takeIf { hosted?.host != null }

    fun findAgentPhones(): AgentPhonesClient? = hosted?.let { link -> hostedBase?.let { AgentPhonesClient(link, it, recordFailure) } }

    fun start() {
        localServer.start()
        publicAddress.start(localServer.httpConfig)
        jobs += scope.launch { status.collectLatest { heartbeat() } }
        jobs += scope.launch { networkSignals().filter { it != NetworkSignal.NONE }.collect { localServer.updatePorts() } }
        jobs += scope.launch { TriggerRunner(scope, transport, brokerCalls, localServer.egress, sandboxes, recordFailure).loop() }
        jobs += scope.launch {
            if (syncAccess() == HostAccess.PAUSED) {
                onClosed()
                return@launch
            }
            localServer.restartPublicListener()
            while (true) {
                heartbeat()
                localServer.updatePorts()
                localServer.updateTailnetName()
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    fun stop(keepsPorts: Boolean = false) {
        jobs.forEach { it.cancel() }
        jobs.clear()
        publicAddress.stop()
        localServer.stop(keepsPorts)
        status.value = HostStatus()
    }

    fun reload() {
        scope.launch {
            if (syncAccess() == HostAccess.PAUSED) {
                onClosed()
                return@launch
            }
            localServer.restartPublicListener()
            if (readHostedSettings() != publicAddress.activeSettings) {
                publicAddress.stop()
                publicAddress.start(localServer.httpConfig)
            }
            heartbeat()
        }
    }

    fun report() {
        scope.launch { heartbeat() }
    }

    fun createLinkCode() {
        scope.launch {
            val link = hosted
            if (link == null) recordFailure("Link code asked with no gateway running")
            val code = link?.createLinkCode() ?: GatewayLinkCode.Failed
            recordFailure.catchAndRecordFailureRethrowingCancellation("Link code report failed") {
                transport.rpc(BrokerMethod.GATEWAY_LINK_CODE, code.toWire())
            }
        }
    }

    fun giveUpHosted(request: String?) {
        scope.launch {
            syncAccess()
            val link = hosted
            if (link != null) {
                link.giveUp(request)
            } else {
                recordEvent("Hosted address give-up asked with no gateway running")
                HostedLink.giveUpWithoutLink(hostedStore, request, recordFailure)
            }
            heartbeat()
        }
    }

    private fun launchHeartbeatPerHostedChangeWithoutCancellingTheLast(link: HostedLink): Job =
        scope.launch {
            launch { link.state.collect { heartbeat() } }
            launch { link.route.collect { heartbeat() } }
            launch { link.readyConnections.collect { heartbeat() } }
        }

    private val endings = ConnectionEndDelivery(recordFailure)

    suspend fun heartbeat() {
        val sent = endings.listSent()
        val base = buildHeartbeat(hosted, hostedBase)
        val report = if (sent.isEmpty()) base else JsonObject(base + (ConnectionReport.ENDED.key to ConnectionReport.ENDED.build(sent)))
        recordFailure.catchAndRecordFailureRethrowingCancellation("Runtime heartbeat reporting failed") {
            withContext(Dispatchers.IO) {
                val candidates = frontHomes.list()
                val reply = transport.rpc(BrokerMethod.RUNTIME_HEARTBEAT, report)
                val live = recordFailure.catchAndRecordFailure("Front home connections reply is malformed") {
                    FrontHomesReply.parse(reply)
                }.getOrNull()
                if (live != null) frontHomes.deleteDisconnected(candidates, live, recordFailure)
                reply
            }
        }
            .onSuccess { r ->
                val reply = r as? JsonObject
                HostedLink.acknowledgeGiveUp(hostedStore, (reply?.get(HostedGiveUpReport.SEEN_AT) as? JsonPrimitive)?.content?.toLongOrNull())
                if (reply?.get(RuntimeHeartbeat.OPEN_KEY)?.toString() == "false") onClosed()
                hosted?.forgetReported(ConnectionReport.READY.parse(base))
                if (reply != null) endings.send(reply, sent) { hosted?.sendConnectionEnded(it) == true }
            }
            .onFailure { status.value = status.value.copy(error = RuntimeFailure(RuntimeFault.BROKER_UNREACHABLE, it.message ?: it.javaClass.simpleName)) }
            .onSuccess { if (status.value.error?.isClearedByReport == true) status.value = status.value.copy(error = null) }
    }

    companion object {
        const val WAKE_LOCK_MARGIN_MS = 60_000L
        private const val HEARTBEAT_INTERVAL_MS = 60_000L
    }
}

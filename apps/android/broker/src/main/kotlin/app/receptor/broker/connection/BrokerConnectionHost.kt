package app.receptor.broker.connection

import android.content.Context
import app.receptor.androidkit.AndroidImageCodec
import app.receptor.androidkit.HeartbeatInput
import app.receptor.androidkit.HeartbeatReport
import app.receptor.androidkit.HostedStore
import app.receptor.androidkit.WakeLockHold
import app.receptor.androidkit.defaultNetworkSignals
import app.receptor.androidkit.readPhoneSocketHeaders
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.commands.PhoneGuide
import receptor.core.mcp.SkillResources
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import receptor.core.connection.NetworkSignal
import receptor.core.connection.RuntimeFailure
import receptor.core.connection.RuntimeFault
import receptor.core.files.FrontHome
import receptor.core.http.TailnetNameMemory
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.prefs.StoredKey.Store
import receptor.core.wire.BrokerMethod
import receptor.core.wire.TrafficPath
import receptor.server.broker.BrokerCalls
import receptor.server.direct.HostStatus
import receptor.server.direct.findTailnetAddress
import receptor.server.direct.findTailnetName
import receptor.server.hosted.AgentPhonesClient
import receptor.server.hosted.HostedLink
import receptor.server.hosted.HostedSettings
import receptor.server.hosted.toHeartbeatState
import receptor.server.http.ConnectionServer
import receptor.server.http.HostAccess
import receptor.server.http.LocalHttpServer
import receptor.server.http.LocalHttpServerConfig
import receptor.server.http.LocalPorts
import receptor.server.mcp.Busy
import receptor.server.mcp.ReceptorTools
import receptor.server.update.UpdateFeedWatch
import receptor.shell.FrontHomes
import java.util.concurrent.ConcurrentHashMap

class BrokerConnectionHost(private val app: BrokerApp) {
    private class Active(
        val instance: String,
        val startedAtMs: Long,
        val scope: CoroutineScope,
        val brokerCalls: BrokerCalls,
        val server: ConnectionServer,
    )

    private val transport by lazy { InProcessBrokerTransport(app) }
    private val frontHomes by lazy { FrontHomes(app.filesDir) }
    private val hostedStore by lazy { HostedStore(app) }
    private val ports by lazy { LocalPorts(BrokerLog::recordFailure) }
    private val wakeLock by lazy { WakeLockHold(app) }
    private val status = MutableStateFlow(HostStatus())
    private val traffic = ConcurrentHashMap<TrafficPath, Long>()
    private val tailnetNameMemory by lazy {
        val prefs = app.getSharedPreferences(Store.SETTINGS.value, Context.MODE_PRIVATE)
        TailnetNameMemory({ prefs.getString(Fixed.TAILNET_NAME.value, null) }, { prefs.edit().putString(Fixed.TAILNET_NAME.value, it).apply() })
    }
    private val busy = object : Busy {
        override fun begin() = wakeLock.begin(ReceptorTools.MAX_TIMEOUT_S * 1000L + ConnectionServer.WAKE_LOCK_MARGIN_MS)
        override fun end() = wakeLock.end()
    }

    private val startsAndStopsInOrder = Dispatchers.IO.limitedParallelism(1)

    @Volatile private var active: Active? = null

    val isStarted: Boolean get() = active != null

    fun start() {
        app.scope.launch(startsAndStopsInOrder) { startOffTheMainThread() }
    }

    fun stop() {
        app.scope.launch(startsAndStopsInOrder) { stopOffTheMainThread() }
    }

    @Synchronized
    private fun startOffTheMainThread() {
        if (active != null) return
        if (app.access.isPaused()) return
        val instance = app.ids.short()
        val startedAtMs = app.clock.now()
        val hostScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            BrokerLog.recordFailure("Broker host background task failed")
            status.value = status.value.copy(error = RuntimeFailure(RuntimeFault.BACKGROUND_TASK_FAILED, "Background task failed: ${e.message ?: e.javaClass.simpleName}"))
        })
        val brokerCalls = BrokerCalls(transport, BrokerLog::recordFailure, app.clock, SessionPhotos(app))
        val updates = UpdateFeedWatch(hostScope, transport, BrokerLog::recordFailure)
        val runner = InProcessReceptorRunner(app)
        val localServer = LocalHttpServer(
            LocalHttpServerConfig(
                createRunner = { runner },
                transport = transport,
                brokerCalls = brokerCalls,
                images = AndroidImageCodec(BrokerLog::recordFailure),
                scope = hostScope,
                busy = busy,
                history = app.connectionHistory.history,
                frontHomes = frontHomes,
                addressCheckKey = { app.addressCheckKey },
                findPublicOrigin = app.prefs::findDirectOrigin,
                ids = app.ids,
                sandboxes = app.codeSandboxes,
                egress = app.codeEgress.tracker,
                sharedFiles = app.sharedFiles,
                skills = SkillResources { principal ->
                    val id = principal.connectionId
                    if (app.access.isPaused() || app.agentPauses.isPaused(id) || app.auth.connection(id)?.grant != principal.grant) {
                        emptyList()
                    } else PhoneGuide.current(app, id).files
                },
                versionName = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "0",
                tailnetNameMemory = tailnetNameMemory,
                onTraffic = { path -> traffic[path] = app.clock.now() },
                uploadStagingDir = app.cacheDir,
                status = status,
                recordFailure = BrokerLog::recordFailure,
                ports = ports,
            ),
        )
        val signals = startNetworkWatch(hostScope, defaultNetworkSignals(app, BrokerLog::recordFailure, app.connectionHistory.history))
        val server = ConnectionServer(
            scope = hostScope,
            transport = transport,
            brokerCalls = brokerCalls,
            frontHomes = frontHomes,
            sandboxes = app.codeSandboxes,
            status = status,
            hostedStore = hostedStore,
            readHostedSettings = ::readHostedSettings,
            syncAccess = ::syncAccess,
            buildHeartbeat = { hosted, hostedBase -> buildHeartbeat(instance, startedAtMs, hosted, hostedBase) },
            localServer = localServer,
            updates = updates,
            networkSignals = { signals },
            socketHeaders = { readPhoneSocketHeaders(app) },
            onClosed = ::stop,
            recordFailure = BrokerLog::recordFailure,
            recordEvent = BrokerLog::recordEvent,
        )
        active = Active(instance, startedAtMs, hostScope, brokerCalls, server)
        server.start()
    }

    @Synchronized
    private fun stopOffTheMainThread() {
        val keepsPorts = app.access.isPaused()
        val current = active
        if (current == null) {
            if (!keepsPorts) ports.close()
            return
        }
        active = null
        app.codeSandboxes.closeAll()
        app.codeEgress.closeAll()
        current.brokerCalls.forgetChecks()
        current.server.stop(keepsPorts)
        current.scope.cancel()
        wakeLock.releaseAll()
    }

    fun holdPortsWhilePaused() {
        app.scope.launch(startsAndStopsInOrder) { holdPortsOffTheMainThread() }
    }

    @Synchronized
    private fun holdPortsOffTheMainThread() {
        if (active != null || !app.prefs.setupDone || !app.access.isPaused()) return
        ports.answerWith(null)
        BrokerLog.runOrLetRecorderHandleFailure("Ports not held while paused") { ports.bind(findTailnetAddress(BrokerLog::recordFailure)) }
        ports.bindPublic(app.prefs.findDirectOrigin())
    }

    fun reload() {
        active?.server?.reload()
    }

    fun report(): Boolean {
        val current = active ?: return false
        current.server.report()
        return true
    }

    fun findAgentPhones(): AgentPhonesClient? = active?.server?.findAgentPhones()

    fun createLinkCode(): Boolean {
        val current = active ?: return false
        current.server.createLinkCode()
        return true
    }

    fun giveUpHosted(request: String?): Boolean {
        val current = active
        if (current != null) {
            current.server.giveUpHosted(request)
            return true
        }
        val instance = app.ids.short()
        val startedAtMs = app.clock.now()
        app.scope.launch {
            BrokerLog.recordEvent("Hosted address give-up asked with no broker host running")
            HostedLink.giveUpWithoutLink(hostedStore, request, BrokerLog::recordFailure)
            BrokerLog.catchAndRecordFailureRethrowingCancellation("Broker give-up heartbeat failed") {
                transport.rpc(BrokerMethod.RUNTIME_HEARTBEAT, buildHeartbeat(instance, startedAtMs, hosted = null, hostedBase = null))
            }
        }
        return true
    }

    fun deleteFrontHome(connectionId: String) {
        val home = FrontHome.find(connectionId) ?: return
        app.scope.launch(Dispatchers.IO) {
            frontHomes.delete(home, BrokerLog::recordFailure)
        }
    }

    private fun readHostedSettings(): HostedSettings {
        app.shell.markHostedConfigRead()
        val p = app.prefs
        return HostedSettings(p.hostedKind, p.gatewayUrl, p.hostedControl, p.gatewaySignIn.toShellCopy())
    }

    private fun syncAccess(): HostAccess {
        app.shell.markHostedConfigRead()
        return if (app.access.isPaused()) HostAccess.PAUSED else HostAccess.OPEN
    }

    private fun buildHeartbeat(
        instance: String,
        startedAtMs: Long,
        hosted: HostedLink?,
        hostedBase: String?,
    ): JsonObject {
        val tailnetIp = findTailnetAddress(BrokerLog::recordFailure)
        return HeartbeatReport.read(
            context = app,
            input = HeartbeatInput(
                instance = instance,
                startedAtMs = startedAtMs,
                running = status.value.running,
                addresses = status.value.addresses,
                takenPorts = status.value.takenPorts,
                errorDetail = status.value.error?.detail,
                hasHostedLink = hosted != null,
                hostedBase = hostedBase,
                hostedRoutePrefix = hosted?.route?.value?.prefix,
                hostedAccount = hosted?.account?.value,
                readyConnections = hosted?.readyConnections?.value,
                hostedState = hosted?.state?.value?.toHeartbeatState(),
                hostedError = (hosted?.state?.value as? HostedLink.State.Failed)?.message,
                giveUp = hostedStore.loadGiveUp(),
                tailnetIp = tailnetIp,
                tailnetName = tailnetIp?.let { findTailnetName(it, BrokerLog::recordFailure) },
                traffic = traffic,
            ),
        )
    }
}

internal fun startNetworkWatch(scope: CoroutineScope, signals: Flow<NetworkSignal>) =
    signals.shareIn(scope, SharingStarted.Eagerly)

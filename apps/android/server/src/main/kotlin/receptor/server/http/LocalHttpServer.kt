package receptor.server.http

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import receptor.core.Clock
import receptor.core.FailureRecorder
import receptor.core.Ids
import receptor.core.catchAndRecordFailure
import receptor.core.connection.PortNumber
import receptor.core.connection.PublicOrigin
import receptor.core.connection.RuntimeFailure
import receptor.core.connection.RuntimeFault
import receptor.core.history.History
import receptor.core.http.HostAllowList
import receptor.core.http.TailnetNameMemory
import receptor.core.mcp.McpServer
import receptor.core.mcp.SkillResources
import receptor.core.wire.TrafficPath
import receptor.shell.ExecOutput
import receptor.shell.FrontHomes
import receptor.shell.ImageCodec
import receptor.server.broker.BrokerCalls
import receptor.server.broker.BrokerTransport
import receptor.server.direct.HostStatus
import receptor.server.direct.findTailnetAddress
import receptor.server.direct.findTailnetName
import receptor.server.egress.EgressTracker
import receptor.server.files.BrokerFileLinks
import receptor.server.files.ConfinedFileLinks
import receptor.server.files.SandboxLinkFiles
import receptor.server.files.SharedFileCopies
import receptor.server.mcp.Busy
import receptor.server.mcp.ReceptorRunner
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.Sandboxes
import receptor.server.mcp.ToolDefs
import java.io.File

class LocalHttpServerConfig(
    val createRunner: () -> ReceptorRunner,
    val transport: BrokerTransport,
    val brokerCalls: BrokerCalls,
    val images: ImageCodec,
    val scope: CoroutineScope,
    val busy: Busy,
    val frontHomes: FrontHomes,
    val ids: Ids,
    val sandboxes: Sandboxes,
    val egress: EgressTracker,
    val versionName: String,
    val tailnetNameMemory: TailnetNameMemory,
    val onTraffic: (TrafficPath) -> Unit,
    val uploadStagingDir: File,
    val status: MutableStateFlow<HostStatus>,
    val recordFailure: FailureRecorder,
    val addressCheckKey: () -> String? = { null },
    val findPublicOrigin: () -> PublicOrigin? = { null },
    val port: Int = LocalHttpServer.DEFAULT_PORT,
    val ports: LocalPorts = LocalPorts(recordFailure, port),
    val findTailnet: () -> String? = { findTailnetAddress(recordFailure) },
    val lookupTailnetName: (String) -> String? = { findTailnetName(it, recordFailure) },
    val history: History = History.None,
    val skills: SkillResources? = null,
    val sharedFiles: SharedFileCopies? = null,
    val onBeforeStart: () -> Unit = {},
)

class LocalHttpServer(private val config: LocalHttpServerConfig) {
    val egress: EgressTracker get() = config.egress
    var httpConfig: HttpConfig? = null
        private set
    @Volatile var boundTailnet: String? = null
        private set
    @Volatile var boundPort: Int = config.port
        private set
    @Volatile private var boundTailnetName: String? = null

    @Synchronized
    fun start() {
        config.onBeforeStart()
        val clock = Clock(System::currentTimeMillis)
        config.frontHomes.list().forEach { ExecOutput.deleteExpired(config.frontHomes.getFolders(it), clock, config.recordFailure) }
        val tools = ReceptorTools(
            receptor = config.createRunner(),
            audit = config.brokerCalls,
            grants = config.brokerCalls,
            images = config.images,
            scope = config.scope,
            busy = config.busy,
            frontHomes = config.frontHomes,
            ids = config.ids,
            sandboxes = config.sandboxes,
            recordInputFailure = { config.recordFailure(it) },
            egress = config.egress,
            sharedFiles = config.sharedFiles,
        )
        val mcp = McpServer(tools, "receptor", config.versionName, ToolDefs::instructions, { config.recordFailure(it) }, config.skills)
        val tailnet = config.findTailnet()
        boundTailnetName = config.tailnetNameMemory.find()
        boundPort = config.port
        val http = HttpConfig(
            history = config.history,
            mcp = mcp,
            authority = config.brokerCalls,
            deviceSetBroker = config.brokerCalls,
            addressCheckKey = config.addressCheckKey,
            allowedHosts = {
                HostAllowList.build(
                    port = boundPort,
                    tailnetAddress = boundTailnet,
                    tailnetName = boundTailnetName.takeIf { boundTailnet != null },
                )
            },
            onTraffic = config.onTraffic,
            fetchClientMetadata = ClientMetadataFetch(config.recordFailure)::fetch,
            recordInputFailure = { config.recordFailure(it) },
            files = ConfinedFileLinks(
                BrokerFileLinks(
                    config.transport,
                    SandboxLinkFiles(config.sandboxes, File(config.uploadStagingDir, UPLOAD_STAGING), config.recordFailure),
                    config.recordFailure,
                ),
                config.frontHomes,
            ),
            busy = config.busy,
        )
        httpConfig = http
        try {
            config.ports.answerWith(http)
            bind(tailnet)
            restartPublicListener()
        } catch (e: Exception) {
            config.recordFailure("Server failed to start")
            config.ports.close()
            config.status.value = config.status.value.copy(
                running = false,
                error = RuntimeFailure(RuntimeFault.SERVER_START_FAILED, "Server failed: ${e.message}"),
            )
        }
    }

    private fun bind(tailnet: String?) {
        config.ports.bind(tailnet)
        boundPort = config.ports.findBoundPort() ?: boundPort
        boundTailnet = tailnet
        config.status.value = config.status.value.copy(
            running = true,
            addresses = config.ports.listHeldAddresses().map { "http://$it:$boundPort/mcp" },
            takenPorts = config.ports.listTaken(),
            error = null,
        )
    }

    @Synchronized
    fun updatePorts() {
        val tailnet = config.findTailnet()
        if (tailnet != boundTailnet || config.ports.listTaken().any { it.number == PortNumber.PRIVATE }) {
            config.recordFailure.catchAndRecordFailure("Server failed to follow the Tailscale address") { bind(tailnet) }
        }
        restartPublicListener()
    }

    @Synchronized
    fun restartPublicListener() {
        config.ports.bindPublic(config.findPublicOrigin())
        config.status.value = config.status.value.copy(takenPorts = config.ports.listTaken())
    }

    @Synchronized
    fun stop(keepsPorts: Boolean = false) {
        if (keepsPorts) config.ports.answerWith(null) else config.ports.close()
    }

    fun updateTailnetName() {
        val tailnet = boundTailnet ?: return
        boundTailnetName = config.tailnetNameMemory.updateFromLookup { config.lookupTailnetName(tailnet) }
    }

    companion object {
        const val DEFAULT_PORT = PortNumber.PRIVATE
        internal const val LOOPBACK = "127.0.0.1"
        private const val UPLOAD_STAGING = "uploads"
    }
}

package receptor.core.wire

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.connection.ListenPort
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayRoute

class RuntimeHeartbeat private constructor(
    val ended: Set<receptor.core.remote.ConnectionRef>,
    val ready: Set<receptor.core.remote.ConnectionRef>,
    val instance: String?,
    val isRunning: Boolean,
    val error: String?,
    val tailnetIp: String?,
    val tailnetName: String?,
    val hostedState: String,
    val hostedUrl: String?,
    val hostedRoute: GatewayRoute?,
    val hostedAccount: GatewayAccount?,
    val hostedError: String?,
    val hostedGiveUp: HostedGiveUpReport?,
    val tailnetBase: String?,
    val takenPorts: Set<ListenPort>,
    val trafficAtMs: Map<TrafficPath, Long>,
    val diagnostics: List<Diagnostic>,
) {
    class Diagnostic(val key: String, val value: JsonElement, val trafficAtMs: Long?, val isVisible: Boolean, val isHostingField: Boolean)

    fun listStatusDiagnostics(): List<Diagnostic> = diagnostics.filter { it.isVisible && !it.isHostingField }

    companion object {
        const val OPEN_KEY = "open"
        const val HOSTED_ROUTE_KEY = "hosted_route"
        const val HOSTED_ACCOUNT_KEY = "hosted_account"
        const val HOSTED_OFF = "off"
        const val HOSTED_CONNECTING = "connecting"
        const val HOSTED_ASLEEP = "asleep"
        const val HOSTED_FAILED = "failed"
        const val HOSTED_GIVEN_UP = "given-up"
        const val HOSTED_NOT_LINKED = "not-linked"
        const val INSTANCE_KEY = "instance"
        const val RUNNING_KEY = "running"
        const val ERROR_KEY = "error"
        const val VERSION_CODE_KEY = "version_code"
        const val SERVER_KEY = "server"
        const val HOSTED_URL_KEY = "hosted_url"
        const val HOSTED_STATE_KEY = "hosted_state"
        const val HOSTED_ERROR_KEY = "hosted_error"
        const val TAILNET_URL_KEY = "tailnet_url"
        const val TAILNET_IP_KEY = "tailnet_ip"
        const val TAILNET_NAME_KEY = "tailnet_name"
        const val TAKEN_PORTS_KEY = "taken_ports"
        private val hiddenKeys = setOf(ConnectionReport.ENDED.key, ConnectionReport.READY.key, INSTANCE_KEY, HOSTED_ROUTE_KEY, HOSTED_ACCOUNT_KEY)
        private val hostingKeys = setOf(
            RUNNING_KEY, ERROR_KEY, SERVER_KEY,
            HOSTED_URL_KEY, HOSTED_ROUTE_KEY, HOSTED_ACCOUNT_KEY, HOSTED_STATE_KEY, HOSTED_ERROR_KEY,
            HostedGiveUpReport.AT, HostedGiveUpReport.REQUEST, HostedGiveUpReport.RESULT,
            TAILNET_URL_KEY, TAILNET_IP_KEY, TAILNET_NAME_KEY, TAKEN_PORTS_KEY,
        )

        private fun isHostingKey(key: String) = key in hostingKeys || key.startsWith(TrafficPath.HEARTBEAT_PREFIX)
        private val instanceFormat = Regex("[a-z0-9]{1,32}")

        fun parse(report: JsonObject): RuntimeHeartbeat {
            fun text(key: String) = (report[key] as? JsonPrimitive)?.content
            return RuntimeHeartbeat(
                ended = ConnectionReport.ENDED.parse(report),
                ready = ConnectionReport.READY.parse(report),
                instance = text(INSTANCE_KEY)?.takeIf(instanceFormat::matches),
                isRunning = text(RUNNING_KEY) == "true",
                error = text(ERROR_KEY),
                tailnetIp = text(TAILNET_IP_KEY),
                tailnetName = text(TAILNET_NAME_KEY),
                hostedState = text(HOSTED_STATE_KEY) ?: "off",
                hostedUrl = text(HOSTED_URL_KEY),
                hostedRoute = text(HOSTED_ROUTE_KEY)?.let(GatewayRoute::parse),
                hostedAccount = GatewayAccount.parse(text(HOSTED_ACCOUNT_KEY)),
                hostedError = text(HOSTED_ERROR_KEY),
                hostedGiveUp = HostedGiveUpReport.parse(text(HostedGiveUpReport.AT), text(HostedGiveUpReport.REQUEST), text(HostedGiveUpReport.RESULT)),
                tailnetBase = text(TAILNET_URL_KEY)?.takeIf { it.isNotEmpty() },
                takenPorts = ListenPort.parse(text(TAKEN_PORTS_KEY)),
                trafficAtMs = TrafficPath.entries.mapNotNull { path -> text(path.heartbeatKey)?.toLongOrNull()?.let { path to it } }.toMap(),
                diagnostics = report.map { (key, value) ->
                    val trafficAtMs = if (key.startsWith(TrafficPath.HEARTBEAT_PREFIX)) (value as? JsonPrimitive)?.content?.toLongOrNull() else null
                    Diagnostic(key, value, trafficAtMs, isVisible = key !in hiddenKeys, isHostingField = isHostingKey(key))
                },
            )
        }
    }
}

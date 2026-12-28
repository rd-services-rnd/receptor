package receptor.core.history

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailure
import receptor.core.gateway.GatewayRequestId

@Serializable
sealed class HistoryEvent {
    abstract val atMs: Long

    @Serializable
    enum class LastStop {
        @SerialName("first_start") FIRST_START,
        @SerialName("updated") UPDATED,
        @SerialName("stopped_by_owner") STOPPED_BY_OWNER,
        @SerialName("stopped_by_system") STOPPED_BY_SYSTEM,
        @SerialName("low_memory") LOW_MEMORY,
        @SerialName("crash") CRASH,
        @SerialName("not_responding") NOT_RESPONDING,
        @SerialName("unknown") UNKNOWN,
    }

    @Serializable
    enum class Reason {
        @SerialName("replaced") REPLACED,
        @SerialName("signed_out") SIGNED_OUT,
        @SerialName("network_lost") NETWORK_LOST,
        @SerialName("relay_closed") RELAY_CLOSED,
        @SerialName("failed") FAILED,
        @SerialName("paused") PAUSED,
        @SerialName("stopped") STOPPED,
    }

    @Serializable
    enum class Network {
        @SerialName("wifi") WIFI,
        @SerialName("mobile") MOBILE,
        @SerialName("vpn") VPN,
        @SerialName("other") OTHER,
        @SerialName("none") NONE,
    }

    @Serializable
    enum class Route {
        @SerialName("mcp") MCP,
        @SerialName("sign_in") SIGN_IN,
        @SerialName("token") TOKEN,
        @SerialName("activity") ACTIVITY,
        @SerialName("health") HEALTH,
        @SerialName("controls") CONTROLS,
        @SerialName("file") FILE,
    }

    @Serializable
    enum class Outcome {
        @SerialName("ok") OK,
        @SerialName("failed") FAILED,
        @SerialName("timed_out") TIMED_OUT,
        @SerialName("unreachable") UNREACHABLE,
    }

    @Serializable
    enum class Work {
        @SerialName("running") RUNNING,
        @SerialName("waiting_for_approval") WAITING_FOR_APPROVAL,
        @SerialName("finished") FINISHED,
    }

    @Serializable
    enum class Renewal {
        @SerialName("started") STARTED,
        @SerialName("finished") FINISHED,
        @SerialName("refused") REFUSED,
        @SerialName("interrupted") INTERRUPTED,
    }

    @Serializable
    enum class Module {
        @SerialName("screen") SCREEN,
        @SerialName("pin") PIN,
        @SerialName("texts") TEXTS,
        @SerialName("code") CODE,
        @SerialName("places") PLACES,
    }

    @Serializable
    @SerialName("process_started")
    data class ProcessStarted(override val atMs: Long, val lastStop: LastStop) : HistoryEvent()

    @Serializable
    @SerialName("socket_opened")
    data class SocketOpened(override val atMs: Long, val clockSkewMs: Long?) : HistoryEvent()

    @Serializable
    @SerialName("socket_closed")
    data class SocketClosed(override val atMs: Long, val reason: Reason, val closeCode: Int?, val lastedMs: Long) : HistoryEvent() {
        init {
            require(lastedMs >= 0)
        }
    }

    @Serializable
    @SerialName("network_changed")
    data class NetworkChanged(override val atMs: Long, val network: Network, val isWorking: Boolean) : HistoryEvent()

    @Serializable
    @SerialName("request_arrived")
    data class RequestArrived(override val atMs: Long, val requestId: String?, val route: Route) : HistoryEvent() {
        init {
            require(requestId == null || GatewayRequestId.isWellFormed(requestId))
        }
    }

    @Serializable
    @SerialName("reply_started")
    data class ReplyStarted(override val atMs: Long, val requestId: String?, val afterMs: Long) : HistoryEvent() {
        init {
            require(requestId == null || GatewayRequestId.isWellFormed(requestId))
            require(afterMs >= 0)
        }
    }

    @Serializable
    @SerialName("reply_ended")
    data class ReplyEnded(override val atMs: Long, val requestId: String?, val durationMs: Long, val outcome: Outcome) : HistoryEvent() {
        init {
            require(requestId == null || GatewayRequestId.isWellFormed(requestId))
            require(durationMs >= 0)
        }
    }

    @Serializable
    @SerialName("request_cancelled")
    data class RequestCancelled(override val atMs: Long, val requestId: String?, val afterMs: Long) : HistoryEvent() {
        init {
            require(requestId == null || GatewayRequestId.isWellFormed(requestId))
            require(afterMs >= 0)
        }
    }

    @Serializable
    @SerialName("work_changed")
    data class WorkChanged(override val atMs: Long, val requestId: String?, val work: Work) : HistoryEvent() {
        init {
            require(requestId == null || GatewayRequestId.isWellFormed(requestId))
        }
    }

    @Serializable
    @SerialName("sign_in_renewal")
    data class SignInRenewal(override val atMs: Long, val renewal: Renewal) : HistoryEvent()

    @Serializable
    @SerialName("module_called")
    data class ModuleCalled(override val atMs: Long, val module: Module, val outcome: Outcome, val durationMs: Long) : HistoryEvent() {
        init {
            require(durationMs >= 0)
        }
    }

    @Serializable
    @SerialName("power_changed")
    data class PowerChanged(override val atMs: Long, val isBatterySaverOn: Boolean, val isIdle: Boolean) : HistoryEvent()

    fun toRow(): String = format.encodeToString(serializer(), this)

    companion object {
        const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_EVENTS = 2000
        private val format = Json { classDiscriminator = "event" }

        fun parse(row: String, recordFailure: FailureRecorder): HistoryEvent? =
            recordFailure.catchAndRecordFailure("Unreadable connection history row") {
                val event = format.decodeFromString(serializer(), row)
                require(event.atMs >= 0 && event.toRow() == row)
                event
            }.getOrNull()
    }
}

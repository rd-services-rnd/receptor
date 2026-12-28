package receptor.core.wire

import kotlinx.serialization.Serializable
import receptor.core.policy.Sessions
import receptor.core.policy.Taint

@Serializable
data class GatewayReads(val brokerInstance: String, val localReads: Long, val hasRunningJob: Boolean) {
    init {
        RuntimeInstance.parse(brokerInstance)
        require(localReads >= 0)
    }

    fun hasReadSince(start: GatewayReads) =
        brokerInstance != start.brokerInstance || start.hasRunningJob || hasRunningJob || localReads != start.localReads

    companion object {
        fun markSourceAndRead(instance: RuntimeInstance, sessions: Sessions, connectionId: String, request: BrokerRequest.GatewayReads): GatewayReads {
            request.source?.let { sessions.mark(connectionId, Taint.OtherDevice(it)) }
            val state = sessions.of(connectionId)
            request.proof?.let { state.transferProof = it }
            return GatewayReads(instance.id, state.localReads, state.runningJobs.isNotEmpty())
        }
    }
}

package receptor.server.egress

import kotlinx.serialization.json.JsonPrimitive
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressAskReply
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import receptor.server.broker.BrokerTransport

class BrokerEgressClient(private val transport: BrokerTransport) : EgressPolicyClient {
    override suspend fun fetchPolicy(slot: SandboxSlot, uid: Int): EgressPolicyReply {
        val raw = transport.rpc(BrokerMethod.EGRESS_POLICY, BrokerRequest.EgressPolicy(slot, uid).toWire())
        return EgressPolicyReply.parse(raw)
    }

    override suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String?): EgressAskOutcome {
        val raw = transport.rpc(
            BrokerMethod.EGRESS_ASK,
            BrokerRequest.EgressAsk(slot, uid, host, port, command, callId).toWire(),
            timeoutMs = ASK_TIMEOUT_MS,
        )
        return EgressAskReply.parse(raw).toOutcome()
    }

    override suspend fun report(payload: EgressReportPayload) {
        val slot = SandboxSlot.findByKey(payload.slot) ?: return
        val reply = transport.rpc(BrokerMethod.EGRESS_REPORT, BrokerRequest.EgressReport(slot, payload).toWire())
        check(reply == JsonPrimitive(true)) { "Egress audit report refused" }
    }

    companion object {
        const val ASK_TIMEOUT_MS = 180_000
    }
}

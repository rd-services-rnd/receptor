package receptor.server.egress

import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload

interface EgressPolicyClient {
    suspend fun fetchPolicy(slot: SandboxSlot, uid: Int): EgressPolicyReply

    suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String? = null): EgressAskOutcome

    suspend fun report(payload: EgressReportPayload)

    object Closed : EgressPolicyClient {
        override suspend fun fetchPolicy(slot: SandboxSlot, uid: Int): EgressPolicyReply = EgressPolicyReply.CLOSED

        override suspend fun askSite(slot: SandboxSlot, uid: Int, host: String, port: Int, command: String?, callId: String?): EgressAskOutcome =
            EgressAskOutcome.UNAVAILABLE

        override suspend fun report(payload: EgressReportPayload) {}
    }
}

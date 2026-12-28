package receptor.server.egress

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.core.wire.EgressAskOutcome
import receptor.core.wire.EgressAskReply
import receptor.core.wire.EgressPolicyReply
import receptor.core.wire.EgressReportPayload
import receptor.server.broker.BrokerTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BrokerEgressClientTest {
    private data class SentRpc(val method: BrokerMethod, val params: JsonObject, val timeoutMs: Int)

    private val sent = mutableListOf<SentRpc>()
    private var handler: (BrokerMethod, JsonObject, Int) -> JsonElement = { _, _, _ -> JsonNull }
    private val client = BrokerEgressClient { method, params, timeoutMs ->
        sent += SentRpc(method, params, timeoutMs)
        handler(method, params, timeoutMs)
    }

    @Test fun fetchPolicySendsSlotAndUidAndParsesReply() = runTest {
        val reply = EgressPolicyReply(InternetAccess.ALLOWED_SITES.key, listOf("example.com"), listOf("bad.test"), "assign-1", "Sam")
        handler = { _, _, _ -> reply.toWire() }

        assertEquals(reply, client.fetchPolicy(SandboxSlot.OFFLINE1, 10_200))
        assertEquals(
            SentRpc(BrokerMethod.EGRESS_POLICY, BrokerRequest.EgressPolicy(SandboxSlot.OFFLINE1, 10_200).toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
            sent.single(),
        )
    }

    @Test fun askSiteUsesAskTimeoutAndMapsOutcome() = runTest {
        handler = { _, _, _ -> EgressAskReply.build(EgressAskOutcome.ALLOWED).toWire() }

        assertEquals(EgressAskOutcome.ALLOWED, client.askSite(SandboxSlot.OFFLINE2, 10_201, "api.example.com", 443, "curl", "call-1"))
        assertEquals(
            SentRpc(
                BrokerMethod.EGRESS_ASK,
                BrokerRequest.EgressAsk(SandboxSlot.OFFLINE2, 10_201, "api.example.com", 443, "curl", "call-1").toWire(),
                BrokerEgressClient.ASK_TIMEOUT_MS,
            ),
            sent.single(),
        )
    }

    @Test fun reportSendsKnownSlotRequiresTrueAndSkipsUnknownSlot() = runTest {
        val payload = EgressReportPayload(SandboxSlot.OFFLINE1.key, "assign-1", "curl")
        handler = { _, _, _ -> JsonPrimitive(true) }

        client.report(payload)
        assertEquals(
            SentRpc(BrokerMethod.EGRESS_REPORT, BrokerRequest.EgressReport(SandboxSlot.OFFLINE1, payload).toWire(), BrokerTransport.DEFAULT_TIMEOUT_MS),
            sent.single(),
        )

        client.report(EgressReportPayload("unknown", "assign-1"))
        assertEquals(1, sent.size)

        handler = { _, _, _ -> JsonPrimitive(false) }
        assertFailsWith<IllegalStateException> { client.report(payload) }
    }
}

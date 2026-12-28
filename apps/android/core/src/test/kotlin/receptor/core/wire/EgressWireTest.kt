package receptor.core.wire

import receptor.core.audit.NetBlockedDetail
import receptor.core.audit.NetReachedHost
import receptor.core.net.EgressBlockReason
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class EgressWireTest {
    private fun pattern(raw: String) = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    @Test fun egressPolicyAskAndReportRequestsRoundTripThroughBrokerRequest() {
        val policyReq = BrokerRequest.EgressPolicy(SandboxSlot.OFFLINE1, 10288)
        val parsedPolicy = assertIs<BrokerRequest.EgressPolicy>(BrokerRequest.parse(BrokerMethod.EGRESS_POLICY.key, policyReq.toWire()))
        assertEquals(SandboxSlot.OFFLINE1, parsedPolicy.slot)
        assertEquals(10288, parsedPolicy.uid)

        val askReq = BrokerRequest.EgressAsk(SandboxSlot.OFFLINE2, 10289, "httpbin.org", 443, "curl https://httpbin.org")
        val parsedAsk = assertIs<BrokerRequest.EgressAsk>(BrokerRequest.parse(BrokerMethod.EGRESS_ASK.key, askReq.toWire()))
        assertEquals(SandboxSlot.OFFLINE2, parsedAsk.slot)
        assertEquals(10289, parsedAsk.uid)
        assertEquals("httpbin.org", parsedAsk.host)
        assertEquals(443, parsedAsk.port)
        assertEquals("curl https://httpbin.org", parsedAsk.command)

        val reportPayload = EgressReportPayload(
            slot = SandboxSlot.OFFLINE1.key,
            assignment = "assign-1",
            command = "bash run.sh",
            reached = listOf(NetReachedHost("api.github.com", 500, 1200)),
            reachedMore = 1,
            blocked = listOf(NetBlockedDetail.build("httpbin.org", 443, EgressBlockReason.ON_BLOCKED_LIST, tries = 3)),
        )
        val parsedReport = assertIs<BrokerRequest.EgressReport>(BrokerRequest.parse(BrokerMethod.EGRESS_REPORT.key, reportPayload.toWire()))
        assertEquals(SandboxSlot.OFFLINE1, parsedReport.slot)
        assertEquals(reportPayload, parsedReport.payload)
    }

    @Test fun egressRepliesParseAndFailClosedOnUnknownValues() {
        val reply = EgressPolicyReply.build(
            InternetAccess.ALLOWED_SITES,
            listOf(pattern("api.github.com")),
            listOf(pattern("httpbin.org")),
            assignment = "a1",
            owner = "Alex",
        )
        val decoded = EgressPolicyReply.parse(reply.toWire())
        assertEquals(InternetAccess.ALLOWED_SITES, decoded.toAccess())
        assertEquals(listOf(pattern("api.github.com")), decoded.toAllowedPatterns())
        assertEquals(listOf(pattern("httpbin.org")), decoded.toBlockedPatterns())
        assertEquals("Alex", decoded.owner)

        assertEquals(InternetAccess.OFF, EgressPolicyReply("bogus").toAccess())
        assertEquals(EgressAskOutcome.ALLOWED, EgressAskReply.parse(EgressAskReply.build(EgressAskOutcome.ALLOWED).toWire()).toOutcome())
        assertEquals(EgressAskOutcome.UNAVAILABLE, EgressAskReply("bogus").toOutcome())
        assertFailsWith<IllegalArgumentException> { BrokerRequest.parse(BrokerMethod.EGRESS_ASK.key, BrokerRequest.EgressAsk(SandboxSlot.OFFLINE1, 10288, "a.com", 0, null).toWire()) }
    }
}

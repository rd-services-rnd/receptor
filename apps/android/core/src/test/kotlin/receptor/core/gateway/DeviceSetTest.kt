package receptor.core.gateway

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.files.DeviceTransfer
import receptor.core.Clock
import receptor.core.policy.SendGate
import receptor.core.policy.Sessions
import receptor.core.protocol.ProtocolFiles
import receptor.core.wire.BrokerRequest
import receptor.core.wire.GatewayReads
import receptor.core.wire.RuntimeInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviceSetTest {
    private val id = "1".repeat(32)
    private val sessions = Sessions(Clock { 0 })
    private val request = BrokerRequest.GatewayReads("grant", DeviceSet.Handle.find("work-2"))

    @Test fun gatewayNamesMatchTheRelayContract() {
        val approval = ProtocolFiles.getObject("device-sets.json").getValue("approval").jsonObject
        assertEquals(approval.getValue("header").jsonPrimitive.content, GatewayApproval.HEADER)
        assertEquals(approval.getValue("version").jsonPrimitive.content, DeviceSet.VERSION)
        assertEquals(approval.getValue("approvalTimeoutMs").jsonPrimitive.content, receptor.core.auth.AuthServer.APPROVAL_TIMEOUT_MS.toString())
        val fields = ProtocolFiles.getObject("device-sets.json").getValue("gateway").jsonObject
        assertEquals(fields.getValue("connectionRefField").jsonPrimitive.content, DeviceSet.CONNECTION_REF)
        assertEquals(fields.getValue("supportHeader").jsonPrimitive.content, DeviceSet.SUPPORT)
        assertEquals(fields.getValue("taintHeader").jsonPrimitive.content, DeviceSet.READ_ON)
        assertEquals(fields.getValue("endField").jsonPrimitive.content, DeviceSet.READ_UNTRUSTED)
    }

    @Test fun onlySetCallsCanCarryThePrivateTransferCredential() {
        val transfer = ProtocolFiles.getObject("device-sets.json").getValue("transfer").jsonObject
        assertEquals(transfer.getValue("path").jsonPrimitive.content, DeviceTransfer.PATH)
        assertEquals(transfer.getValue("proof").jsonPrimitive.content, DeviceTransfer.PROOF)
        assertEquals(transfer.getValue("source").jsonPrimitive.content, DeviceTransfer.SOURCE)
        assertEquals(transfer.getValue("filename").jsonPrimitive.content, DeviceTransfer.FILENAME)
        val proof = "p".repeat(64)
        fun parse(prefix: String) = GatewayInput.parse(
            """{"t":"req","id":"$id","method":"POST","path":"/mcp","body":"","headers":{$prefix"x-receptor-transfer":"$proof"}}""",
        ) {}
        assertEquals(GatewayInput.Invalid, parse(""))
        val accepted = parse(""""x-receptor-device-sets":"1",""") as GatewayInput.Request
        val call = accepted.call as DeviceSet.Call.Member
        GatewayReads.markSourceAndRead(RuntimeInstance.parse(id), sessions, id, BrokerRequest.GatewayReads("grant", null, call.proof))
        assertEquals(proof, sessions.of(id).transferProof?.value)
        assertEquals(null, sessions.of("other").transferProof)
    }

    @Test fun malformedSourcesNeverBecomeCleanCalls() {
        fun parse(headers: String) = GatewayInput.parse(
            """{"t":"req","id":"$id","method":"POST","path":"/mcp","body":"","headers":{$headers}}""",
        ) {}
        val support = """"x-receptor-device-sets":"1""""
        assertEquals(GatewayInput.Invalid, parse(""""x-receptor-read-on":"work""""))
        for (bad in listOf("", "all", "work space", "a".repeat(65), "work--2", "work\\n")) {
            assertEquals(GatewayInput.Invalid, parse("""$support,"x-receptor-read-on":"$bad""""))
        }
        assertEquals(GatewayInput.Invalid, parse("""$support,"x-receptor-read-on":"one","X-Receptor-Read-On":"two""""))
        assertTrue(parse("""$support,"x-receptor-read-on":"work-2"""") is GatewayInput.Request)
    }

    @Test fun aRemoteReadAsksLocallyWithoutBeingReportedBackAsANewRead() {
        val state = sessions.of("target")
        val before = GatewayReads.markSourceAndRead(RuntimeInstance.parse("broker"), sessions, "target", BrokerRequest.GatewayReads("grant", null))
        val after = GatewayReads.markSourceAndRead(RuntimeInstance.parse("broker"), sessions, "target", request)
        assertEquals("beta recently read other people's words on work-2", state.buildWarning("beta"))
        assertTrue(SendGate.shouldAsk(false, true, state.tainted))
        assertFalse(sessions.of("another").tainted)
        assertFalse(after.hasReadSince(before))
        state.markSeenUpTo(state.untrustedReads)
        assertFalse(state.tainted)
    }

    @Test fun aLocalReadSurvivesApprovalWithinTheCall() {
        val start = GatewayReads.markSourceAndRead(RuntimeInstance.parse("broker"), sessions, "target", request)
        val state = sessions.of("target")
        sessions.markUntrusted("target", "a message")
        state.markSeenUpTo(state.untrustedReads)
        val end = GatewayReads.markSourceAndRead(RuntimeInstance.parse("broker"), sessions, "target", BrokerRequest.GatewayReads("grant", null))
        assertTrue(end.hasReadSince(start))
        assertTrue(start.copy(brokerInstance = "restarted").hasReadSince(start))
        assertTrue(start.copy(hasRunningJob = true).hasReadSince(start))
        assertTrue(start.hasReadSince(start.copy(hasRunningJob = true)))
    }
}

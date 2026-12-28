package receptor.server.hosted

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.gateway.DeviceSet
import receptor.core.policy.Sessions
import receptor.core.wire.BrokerRequest
import receptor.core.wire.GatewayReads
import receptor.core.wire.RuntimeInstance
import receptor.server.broker.BrokerCalls
import receptor.server.broker.BrokerTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GatewayReadsTest : GatewayLinkFixture() {
    private val sessions = Sessions(Clock { 0 })
    private val reads = mutableListOf<BrokerRequest.GatewayReads>()
    private var readDuringCall = false

    init {
        deviceSetBroker = BrokerCalls(BrokerTransport { method, params, _ ->
            when (val request = BrokerRequest.parse(method.key, params)) {
                BrokerRequest.ApprovalSupport -> JsonPrimitive("x-receptor-approval")
                BrokerRequest.GatewaySupport -> JsonPrimitive(DeviceSet.VERSION)
                is BrokerRequest.GatewayReads -> {
                    val connection = requireNotNull(auth.connectionForGrant(request.grant))
                    reads += request
                    if (readDuringCall && reads.size == 2) sessions.markUntrusted(connection.id, "a message")
                    val snapshot = GatewayReads.markSourceAndRead(RuntimeInstance.parse("broker"), sessions, connection.id, request)
                    ReceptorJson.encodeToJsonElement(GatewayReads.serializer(), snapshot)
                }
                else -> error("Unexpected broker request")
            }
        }, {})
    }

    private fun call(token: String?, stream: Boolean) =
        request(id(1), token, "tools/call", execParams("echo ok"), "exec", sse = stream)
            .replace(""""headers":{""", """"headers":{"x-receptor-device-sets":"1","x-receptor-read-on":"tablet",""")

    @Test fun aSetCallMarksTheVerifiedGrantAndReportsTheReadOnTheFinalFrame() = gateway {
        val token = signIn()
        val principal = requireNotNull(auth.check(token, "$gatewayBase/mcp"))
        readDuringCall = true
        toPhone.send(call(token, true))
        val reply = awaitReply(id(1))
        assertEquals(200, reply.status)
        assertEquals("1", advertisedSupport)
        assertEquals("1", advertisedApproval)
        assertEquals(listOf(principal.grant, principal.grant), reads.map { it.grant })
        assertEquals(listOf("tablet", null), reads.map { it.source?.value })
        assertTrue(reply.end.getValue("readUntrusted").jsonPrimitive.boolean)
    }

    @Test fun aCleanJsonReplyReportsFalseAndOrdinaryCallsOmitTheField() = gateway {
        val token = signIn()
        toPhone.send(call(token, false))
        assertEquals(JsonPrimitive(false), awaitReply(id(1)).end["readUntrusted"])
        toPhone.send(request(id(2), token, "tools/list"))
        assertNull(awaitReply(id(2)).end["readUntrusted"])
        assertEquals(2, reads.size)
    }

    @Test fun aBrokerWithOnlySetSupportKeepsManualPairing() {
        deviceSetBroker = BrokerCalls(BrokerTransport { _, _, _ -> JsonPrimitive(DeviceSet.VERSION) }, {})
        gateway {
            toPhone.send(request(id(1), signIn(), "tools/list"))
            assertEquals(200, awaitReply(id(1)).status)
            assertEquals("1", advertisedSupport)
            assertNull(advertisedApproval)
        }
    }

    @Test fun anOlderBrokerCannotAdvertiseOrRunSetCalls() {
        deviceSetBroker = BrokerCalls(BrokerTransport { _, _, _ -> error("Unsupported method") }, {})
        gateway {
            toPhone.send(call(signIn(), false))
            val reply = awaitReply(id(1))
            assertNull(advertisedSupport)
            assertEquals(500, reply.status)
            assertNull(reply.end["readUntrusted"])
            toPhone.send(request(id(2), signIn(), "tools/list"))
            assertEquals(200, awaitReply(id(2)).status)
        }
    }

    @Test fun anUnauthenticatedRequestCannotMarkASession() = gateway {
        toPhone.send(call(null, false))
        val reply = awaitReply(id(1))
        assertEquals(401, reply.status)
        assertNull(reply.end["readUntrusted"])
        assertTrue(reads.isEmpty())
    }
}

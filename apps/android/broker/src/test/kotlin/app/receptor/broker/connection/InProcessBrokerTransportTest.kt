package app.receptor.broker.connection

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolName
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import receptor.core.wire.CallGrantReply
import receptor.core.wire.CallTarget
import receptor.core.wire.ExecMode
import receptor.core.wire.ToolRecordReply
import receptor.server.broker.BrokerCalls
import receptor.server.mcp.ToolAdmission
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class InProcessBrokerTransportTest {
    private val principal = Principal("conn1", "client1", "Claude", "rg_1", ExecMode.RECEPTOR)

    @Test fun parsesAndDispatchesAuthAvailableAndAuditRecordThroughBrokerCalls() = runBlocking {
        val seen = mutableListOf<BrokerRequest>()
        var isAvailable = true
        var auditReply: ToolRecordReply = ToolRecordReply.Recorded
        val transport = InProcessBrokerTransport { request ->
            seen += request
            when (request) {
                BrokerRequest.Available -> JsonPrimitive(isAvailable)
                is BrokerRequest.Audit -> auditReply.toWire()
                is BrokerRequest.CreateGrant -> CallGrantReply.Granted("rc_1", CallTarget.Receptor).toWire()
                is BrokerRequest.EndGrant -> JsonPrimitive(true)
                else -> error("Unexpected request: $request")
            }
        }
        val failures = mutableListOf<String>()
        val calls = BrokerCalls(transport, failures::add)

        assertTrue(calls.available())
        isAvailable = false
        assertFalse(calls.available())

        val recorded = calls.recordBeforeRunning(principal, ToolName.EXEC, """{"cmd":"receptor help"}""", "started")
        assertEquals(ToolAdmission.Recorded, recorded)

        auditReply = ToolRecordReply.Refused("Paused")
        val refused = calls.recordBeforeRunning(principal, ToolName.EXEC, """{"cmd":"receptor help"}""", "started")
        assertEquals(ToolAdmission.Refused("Paused"), refused)

        val grant = calls.createCallGrant(principal, 60_000L)
        assertEquals(CallGrantReply.Granted("rc_1", CallTarget.Receptor), grant)
        calls.deleteCallGrant("rc_1")

        assertEquals(6, seen.size)
        assertIs<BrokerRequest.Available>(seen[0])
        val audit = assertIs<BrokerRequest.Audit>(seen[2])
        assertEquals("rg_1", audit.grant)
        assertEquals("exec", audit.tool)
        assertEquals("""{"cmd":"receptor help"}""", audit.detail)
        assertEquals("started", audit.outcome)
        val create = assertIs<BrokerRequest.CreateGrant>(seen[4])
        assertEquals("rg_1", create.connectionGrant)
        assertEquals(60_000L, create.lifetimeMs)
        val end = assertIs<BrokerRequest.EndGrant>(seen[5])
        assertEquals("rc_1", end.grant)
        assertEquals(emptyList(), failures)
    }

    @Test fun rejectsMalformedParams(): Unit = runBlocking {
        val transport = InProcessBrokerTransport { error("Must not be called") }
        assertFailsWith<IllegalArgumentException> {
            transport.rpc(BrokerMethod.GRANT_END, JsonObject(emptyMap()), 1_000)
        }
        assertFailsWith<IllegalArgumentException> {
            transport.rpc(BrokerMethod.GRANT_CREATE, buildJsonObject { put("connection_grant", "rg_1") }, 1_000)
        }
    }

    @Test fun timeoutThrowsIoExceptionInsteadOfCancellationException(): Unit = runBlocking {
        val transport = InProcessBrokerTransport {
            delay(500L)
            JsonPrimitive(true)
        }
        assertFailsWith<IOException> {
            transport.rpc(BrokerMethod.AUTH_AVAILABLE, JsonObject(emptyMap()), timeoutMs = 25)
        }
    }
}

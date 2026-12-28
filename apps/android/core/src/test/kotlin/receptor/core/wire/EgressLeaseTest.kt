package receptor.core.wire

import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EgressLeaseTest {
    private val value = SandboxAssignment(SandboxSlot.OFFLINE1, 10001, "active")

    @Test fun onlyOfflineAssignmentsWithTypedIdentityCanOpen() {
        val json = EgressLease.toOpenJson(value)
        assertEquals("""{"slot":"offline1","uid":10001,"assignment":"active"}""", json)
        assertEquals(value, EgressLease.parseOpen(json))
        listOf(
            json.replace("offline1", "online1"), json.replace("10001", "-1"),
            json.replace("10001", "\"10001\""), json.replace("active", ""),
            json.replace("10001", "10001,\"uid\":2"),
        ).forEach { assertFailsWith<IllegalArgumentException> { EgressLease.parseOpen(it) } }
        assertFailsWith<IllegalArgumentException> { EgressLease.parseClose(json) }
        val key = EgressLease(value.slot, value.id)
        assertEquals(key, EgressLease.parseClose(key.toCloseJson()))
    }

    @Test fun askGetsItsIdentityFromTheLeaseAndRejectsInjectedFields() {
        val request = BrokerRequest.EgressAsk(value.slot, value.uid, "example.org", 443, "fetch", "call-id")
        val json = EgressLease.toAskJson(request)
        assertEquals("""{"host":"example.org","port":443,"command":"fetch","call":"call-id"}""", json)
        assertEquals(request.toWire(), EgressLease.parseAsk(json, value).toWire())
        assertFailsWith<IllegalArgumentException> { EgressLease.parseAsk(request.toWire().toString(), value) }
        assertFailsWith<IllegalArgumentException> { EgressLease.parseAsk(json.replace("443", "65536"), value) }
    }

    @Test fun reportsCannotCrossAnAssignmentOrSlotBoundary() {
        val report = EgressReportPayload(value.slot.key, value.id)
        val json = report.toWire().toString()
        assertEquals(report, EgressLease.parseReport(json, value).payload)
        assertFailsWith<IllegalArgumentException> { EgressLease.parseReport(json, value.copy(id = "next")) }
        assertFailsWith<IllegalArgumentException> { EgressLease.parseReport(json, value.copy(slot = SandboxSlot.OFFLINE2)) }
    }
}

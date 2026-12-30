package receptor.server.http

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import receptor.core.remote.ConnectionRef
import receptor.core.wire.ConnectionReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConnectionEndDeliveryTest {
    @Test fun `a failed socket write leaves the heartbeat successful and only flushed refs are acknowledged`() = runTest {
        val first = ConnectionRef.parse("first")
        val second = ConnectionRef.parse("second")
        val reply = JsonObject(mapOf(ConnectionReport.ENDED.key to ConnectionReport.ENDED.build(setOf(first, second))))
        val failures = mutableListOf<String>()
        val delivery = ConnectionEndDelivery(failures::add)
        delivery.send(reply, emptySet()) { if (it == first) error("Closed") else true }
        assertEquals(1, failures.size)
        assertEquals(setOf(second), delivery.listSent())
        delivery.send(JsonObject(mapOf(ConnectionReport.ENDED.key to ConnectionReport.ENDED.build(setOf(first)))), delivery.listSent()) { true }
        assertEquals(setOf(first), delivery.listSent())
        delivery.send(JsonObject(emptyMap()), delivery.listSent()) { error("Unexpected write") }
        assertTrue(delivery.listSent().isEmpty())
        assertEquals(1, failures.size)
    }
}

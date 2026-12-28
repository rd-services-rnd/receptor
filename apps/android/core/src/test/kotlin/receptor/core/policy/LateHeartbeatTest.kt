package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LateHeartbeatTest {
    private val stop = ShellStop.Sent(instance = "old", atMs = 1_000)

    @Test fun `a heartbeat from the stopped instance after the grace period is late`() {
        val late = LateHeartbeat.find(stop, "old", nowMs = 1_000 + LateHeartbeat.GRACE_MS)
        assertEquals("old", late?.instance)
        assertEquals(LateHeartbeat.GRACE_MS, late?.sinceStopMs)
        assertEquals(LateHeartbeat.GRACE_MS / 1000, late?.sinceStopSeconds)
    }

    @Test fun `a heartbeat already on its way when the stop was sent is not late`() {
        assertNull(LateHeartbeat.find(stop, "old", nowMs = 1_000 + LateHeartbeat.GRACE_MS - 1))
    }

    @Test fun `a heartbeat from a fresh instance is not late`() {
        assertNull(LateHeartbeat.find(stop, "new", nowMs = 1_000_000))
    }

    @Test fun `a heartbeat without an instance is not judged`() {
        assertNull(LateHeartbeat.find(stop, null, nowMs = 1_000_000))
    }

    @Test fun `no heartbeat is late when no stop was sent`() {
        assertNull(LateHeartbeat.find(ShellStop.NoneSent, "old", nowMs = 1_000_000))
    }

    @Test fun `a stop sent before any heartbeat names no instance`() {
        assertEquals(ShellStop.NoneSent, ShellStop.build(lastInstance = null, nowMs = 5))
        assertEquals(ShellStop.Sent("old", 5), ShellStop.build(lastInstance = "old", nowMs = 5))
    }
}

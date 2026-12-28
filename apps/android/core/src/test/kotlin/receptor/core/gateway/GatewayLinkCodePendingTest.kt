package receptor.core.gateway

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GatewayLinkCodePendingTest {
    @Test fun `a pending link code request times out once its timeout passes`() {
        val pending = GatewayLinkCodePending(requestId = 1L, startedAtMs = 1_000L, runtimeInstance = "inst1")
        assertFalse(pending.isTimedOut(1_000L + GatewayLinkCodePending.TIMEOUT_MS - 1))
        assertTrue(pending.isTimedOut(1_000L + GatewayLinkCodePending.TIMEOUT_MS))
    }

    @Test fun `a heartbeat from a new runtime instance or with a start error recovers a stuck link code request`() {
        val pending = GatewayLinkCodePending(requestId = 1L, startedAtMs = 1_000L, runtimeInstance = "inst1")
        assertFalse(pending.shouldFailOnHeartbeat("inst1", startError = null, nowMs = 2_000L))
        assertTrue(pending.shouldFailOnHeartbeat("inst2", startError = null, nowMs = 2_000L))
        assertTrue(pending.shouldFailOnHeartbeat("inst1", startError = "socket held", nowMs = 2_000L))
        assertTrue(pending.shouldFailOnHeartbeat(null, startError = null, nowMs = 1_000L + GatewayLinkCodePending.TIMEOUT_MS))
    }

    @Test fun `a cold-started runtime reporting its first instance does not fail the request`() {
        val pending = GatewayLinkCodePending(requestId = 1L, startedAtMs = 1_000L, runtimeInstance = null)
        assertFalse(pending.shouldFailOnHeartbeat("inst1", startError = null, nowMs = 2_000L))
        assertTrue(pending.shouldFailOnHeartbeat("inst1", startError = "socket held", nowMs = 2_000L))
    }
}

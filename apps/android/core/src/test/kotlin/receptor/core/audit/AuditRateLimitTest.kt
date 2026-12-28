package receptor.core.audit

import receptor.core.Clock
import kotlin.test.Test
import kotlin.test.assertEquals

class AuditRateLimitTest {
    private var nowMs = 0L
    private val limit = AuditRateLimit(maxPerWindow = 3, windowMs = 60_000, clock = Clock { nowMs })

    @Test fun entriesPastTheCapInOneWindowAreNotAdmitted() {
        assertEquals(listOf(true, true, true, false, false), List(5) { limit.admit() })
    }

    @Test fun theWindowSlides() {
        repeat(3) { limit.admit() }
        nowMs = 59_999
        assertEquals(false, limit.admit())
        nowMs = 60_000
        assertEquals(listOf(true, true, true, false), List(4) { limit.admit() })
    }
}

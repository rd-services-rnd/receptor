package receptor.core.sandbox

import receptor.core.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CodeRunBudgetTest {
    @Test fun pausesTimeAccountingDuringOwnerWaitsAndResumesAfterwards() {
        var now = 1_000L
        val budget = CodeRunBudget(timeoutMs = 5_000L, clock = Clock { now })

        now += 2_000L
        assertEquals(3_000L, budget.advance(isHeld = false))
        assertFalse(budget.isExpired())

        now += 60_000L
        assertEquals(3_000L, budget.advance(isHeld = true))
        assertFalse(budget.isExpired())

        now += 2_500L
        assertEquals(500L, budget.advance(isHeld = false))
        assertFalse(budget.isExpired())

        now += 500L
        assertEquals(0L, budget.advance(isHeld = false))
        assertTrue(budget.isExpired())
    }

    @Test fun refusesOutOfRangeTimeouts() {
        val clock = Clock { 0L }
        assertFailsWith<IllegalArgumentException> { CodeRunBudget(0L, clock) }
        assertFailsWith<IllegalArgumentException> { CodeRunBudget(-10L, clock) }
        assertFailsWith<IllegalArgumentException> { CodeRunBudget(SandboxLaunch.MAX_TIMEOUT_MS + 1, clock) }
    }
}

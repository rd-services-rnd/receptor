package receptor.server.mcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CallSummaryTest {
    private fun ok(command: String) = CallSummary.Step(true, command)
    private fun failed(command: String, reason: String? = null) = CallSummary.Step(false, command, reason)
    private fun summary(vararg steps: CallSummary.Step, asked: Int = 0) = CallSummary(steps.toList(), asked, "Sam")

    @Test fun `a single failed step adds no line because its own error says what failed`() {
        assertNull(summary(failed("receptor screen tap --text Delete", "not-found")).failureLine())
    }

    @Test fun `steps that all succeed add no line`() {
        assertNull(summary(ok("receptor a"), ok("receptor b")).failureLine())
    }

    @Test fun `a failure among several steps names the step, its reason and what ran after it`() {
        val steps = List(8) { ok("receptor screen read") } + failed("receptor screen tap --text Delete", "not-found: no match")
        assertEquals(
            "[receptor: 8 steps ok; step 9 failed: screen tap --text Delete (not-found: no match); nothing ran after it]",
            summary(*steps.toTypedArray()).failureLine(),
        )
    }

    @Test fun `a first step failure with later steps counts what ran after it`() {
        assertEquals(
            "[receptor: step 1 failed: sms send; 1 more ran after it]",
            summary(failed("receptor sms send"), ok("receptor screen read")).failureLine(),
        )
    }

    @Test fun `one step ok before a failure is singular`() {
        assertEquals(
            "[receptor: 1 step ok; step 2 failed: b; 2 more ran after it]",
            summary(ok("receptor a"), failed("receptor b"), ok("receptor c"), ok("receptor d")).failureLine(),
        )
    }

    @Test fun `the batch hint appears only from the second request`() {
        assertNull(summary(asked = 1).batchHint())
        assertEquals(
            "[receptor: this call asked Sam 2 times. Several in one job? Use receptor batch and they are asked once.]",
            summary(asked = 2).batchHint(),
        )
    }
}

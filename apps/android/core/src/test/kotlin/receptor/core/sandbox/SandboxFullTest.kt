package receptor.core.sandbox

import receptor.core.Exit
import receptor.core.cli.Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SandboxFullTest {
    private val small = SandboxUsage(totalBytes = 10L, runningJobs = 0, fileCount = 1)
    private val full = SandboxUsage(totalBytes = SandboxLimit.ONE_GB.bytes, runningJobs = 0, fileCount = 1)

    @Test fun aSandboxThatAnsweredBeforeAndStopsAnsweringIsRefused() {
        val read = SandboxUsageRead.build(lastAnswer = small, answer = null)
        val refusal = SandboxFull.findRefusal(SandboxLimit.ONE_GB, read, "Sam")
        assertEquals(Reason.SANDBOX_FULL, refusal?.refusal)
        assertEquals(Exit.UNAVAILABLE, refusal?.code)
        assertEquals("This agent's sandbox didn't answer when Receptor checked its size.", refusal?.message)
        assertEquals("Try again in a moment. If it still fails, ask Sam to delete its sandbox in Receptor.", refusal?.hint)
    }

    @Test fun aFirstReadThatFailsIsNotRefused() {
        val read = SandboxUsageRead.build(lastAnswer = null, answer = null)
        assertEquals(SandboxUsageRead.NeverAnswered, read)
        assertNull(SandboxFull.findRefusal(SandboxLimit.ONE_GB, read, "Sam"))
    }

    @Test fun anAnswerAfterSilenceIsJudgedOnItsOwnSize() {
        val read = SandboxUsageRead.build(lastAnswer = full, answer = small)
        assertEquals(SandboxUsageRead.Answered(small), read)
        assertNull(SandboxFull.findRefusal(SandboxLimit.ONE_GB, read, "Sam"))
    }

    @Test fun anAnswerAtTheLimitIsRefusedAsFull() {
        val refusal = SandboxFull.findRefusal(SandboxLimit.ONE_GB, SandboxUsageRead.build(lastAnswer = null, answer = full), "Sam")
        assertEquals(Reason.SANDBOX_FULL, refusal?.refusal)
        assertEquals("This agent's sandbox is full.", refusal?.message)
    }

    @Test fun aSilentSandboxKeepsItsLastAnswerForDisplay() {
        assertEquals(small, SandboxUsageRead.build(lastAnswer = small, answer = null).lastKnownUsage)
        assertNull(SandboxUsageRead.NeverAnswered.lastKnownUsage)
    }
}

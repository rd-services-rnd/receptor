package receptor.core.policy

import receptor.core.policy.AgentRemoval.StoppedJobs
import receptor.core.sandbox.SandboxUsage
import kotlin.test.Test
import kotlin.test.assertEquals

class AgentRemovalTest {
    private val usage = SandboxUsage(totalBytes = 14_000_000, runningJobs = 1, fileCount = 38)

    @Test fun aMeasuredSandboxNamesItsSizeAndRunningJobs() {
        assertEquals(
            AgentRemoval(AgentRemoval.Sandbox.Measured(14_000_000), deletedTriggers = 3, stoppedJobs = StoppedJobs.Counted(1)),
            AgentRemoval.build(true, usage, 3),
        )
    }

    @Test fun aSandboxWithNoUsageIsStillListedAndItsProgramsStillStop() {
        assertEquals(AgentRemoval(AgentRemoval.Sandbox.Unmeasured, deletedTriggers = null, stoppedJobs = StoppedJobs.Uncounted), AgentRemoval.build(true, null, 0))
    }

    @Test fun onlyWhatIsStoppedOrDeletedIsListed() {
        assertEquals(AgentRemoval(null, null, null), AgentRemoval.build(false, usage, 0))
        assertEquals(AgentRemoval(AgentRemoval.Sandbox.Measured(14_000_000), null, null), AgentRemoval.build(true, usage.copy(runningJobs = 0), 0))
    }

    @Test fun disconnectingSeveralAgentsAddsTheirTriggersAndProgramsAndListsNoSandbox() {
        val claude = AgentRemoval.build(true, usage.copy(runningJobs = 2), 1)
        val beta = AgentRemoval.build(true, usage, 2)
        val reader = AgentRemoval.build(false, null, 0)
        assertEquals(AgentRemoval(null, deletedTriggers = 3, stoppedJobs = StoppedJobs.Counted(3)), AgentRemoval.buildWithoutSandboxes(listOf(claude, beta, reader)))
        assertEquals(AgentRemoval(null, null, null), AgentRemoval.buildWithoutSandboxes(listOf(reader, reader)))
    }

    @Test fun oneUncountedSandboxMeansProgramsStopWithoutACount() {
        val counted = AgentRemoval.build(true, usage, 0)
        val uncounted = AgentRemoval.build(true, null, 0)
        assertEquals(StoppedJobs.Uncounted, AgentRemoval.buildWithoutSandboxes(listOf(counted, uncounted)).stoppedJobs)
    }
}

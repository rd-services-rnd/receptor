package receptor.core.sandbox

import receptor.core.cli.TriggerInput
import kotlin.test.Test
import kotlin.test.assertEquals

class SandboxStopsTest {
    private val run = TriggerInput.Action.RUN
    private val webhook = TriggerInput.Action.WEBHOOK

    private fun usage(jobs: Int) = SandboxUsage(totalBytes = 14_000_000, runningJobs = jobs, fileCount = 38)

    @Test fun onlyTriggersThatRunCodeAreCodeTriggers() {
        assertEquals(2, SandboxStops.countCodeTriggers(listOf(run, webhook, run)))
        assertEquals(0, SandboxStops.countCodeTriggers(listOf(webhook)))
    }

    @Test fun runningJobsAndCodeTriggersAreCountedAsWhatStops() {
        assertEquals(SandboxStops.JobsAndCodeTriggers(1, 2), SandboxStops.build(usage(1), listOf(run, run, webhook)))
        assertEquals(SandboxStops.Jobs(3), SandboxStops.build(usage(3), listOf(webhook)))
        assertEquals(SandboxStops.CodeTriggers(1), SandboxStops.build(usage(0), listOf(run)))
        assertEquals(SandboxStops.CodeTriggers(1), SandboxStops.build(null, listOf(run)))
    }

    @Test fun noJobsAndNoCodeTriggersMeansNothingStops() {
        assertEquals(SandboxStops.None, SandboxStops.build(usage(0), listOf(webhook)))
        assertEquals(SandboxStops.None, SandboxStops.build(null, emptyList()))
    }
}

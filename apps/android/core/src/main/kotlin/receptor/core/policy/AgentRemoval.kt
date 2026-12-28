package receptor.core.policy

import receptor.core.sandbox.SandboxUsage

data class AgentRemoval(val sandbox: Sandbox?, val deletedTriggers: Int?, val stoppedJobs: StoppedJobs?) {
    sealed interface Sandbox {
        data class Measured(val bytes: Long) : Sandbox

        data object Unmeasured : Sandbox
    }

    sealed interface StoppedJobs {
        data class Counted(val count: Int) : StoppedJobs

        data object Uncounted : StoppedJobs
    }

    companion object {
        fun build(hasSandbox: Boolean, usage: SandboxUsage?, triggerCount: Int): AgentRemoval {
            val measured = usage?.takeIf { hasSandbox }
            return AgentRemoval(
                sandbox = if (!hasSandbox) null else measured?.let { Sandbox.Measured(it.totalBytes) } ?: Sandbox.Unmeasured,
                deletedTriggers = triggerCount.takeIf { it > 0 },
                stoppedJobs = when {
                    !hasSandbox -> null
                    measured == null -> StoppedJobs.Uncounted
                    else -> toCounted(measured.runningJobs)
                },
            )
        }

        fun buildWithoutSandboxes(removals: List<AgentRemoval>): AgentRemoval {
            val jobs = removals.mapNotNull { it.stoppedJobs }
            return AgentRemoval(
                sandbox = null,
                deletedTriggers = removals.sumOf { it.deletedTriggers ?: 0 }.takeIf { it > 0 },
                stoppedJobs = if (StoppedJobs.Uncounted in jobs) StoppedJobs.Uncounted else toCounted(jobs.filterIsInstance<StoppedJobs.Counted>().sumOf { it.count }),
            )
        }

        private fun toCounted(runningJobs: Int): StoppedJobs? = runningJobs.takeIf { it > 0 }?.let(StoppedJobs::Counted)
    }
}

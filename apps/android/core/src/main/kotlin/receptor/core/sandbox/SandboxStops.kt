package receptor.core.sandbox

import receptor.core.cli.TriggerInput

sealed interface SandboxStops {
    data object None : SandboxStops

    data class Jobs(val count: Int) : SandboxStops

    data class CodeTriggers(val count: Int) : SandboxStops

    data class JobsAndCodeTriggers(val jobs: Int, val codeTriggers: Int) : SandboxStops

    companion object {
        fun countCodeTriggers(triggerActions: List<String>): Int = triggerActions.count { it == TriggerInput.Action.RUN }

        fun build(usage: SandboxUsage?, triggerActions: List<String>): SandboxStops {
            val jobs = usage?.runningJobs ?: 0
            val codeTriggers = countCodeTriggers(triggerActions)
            return when {
                jobs > 0 && codeTriggers > 0 -> JobsAndCodeTriggers(jobs, codeTriggers)
                jobs > 0 -> Jobs(jobs)
                codeTriggers > 0 -> CodeTriggers(codeTriggers)
                else -> None
            }
        }
    }
}

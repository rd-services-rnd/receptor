package receptor.core.sandbox

sealed interface SandboxUsageRead {
    val lastKnownUsage: SandboxUsage?

    data class Answered(val usage: SandboxUsage) : SandboxUsageRead {
        override val lastKnownUsage: SandboxUsage get() = usage
    }

    data object NeverAnswered : SandboxUsageRead {
        override val lastKnownUsage: SandboxUsage? get() = null
    }

    data class StoppedAnswering(val lastUsage: SandboxUsage) : SandboxUsageRead {
        override val lastKnownUsage: SandboxUsage get() = lastUsage
    }

    companion object {
        fun build(lastAnswer: SandboxUsage?, answer: SandboxUsage?): SandboxUsageRead = when {
            answer != null -> Answered(answer)
            lastAnswer != null -> StoppedAnswering(lastAnswer)
            else -> NeverAnswered
        }
    }
}

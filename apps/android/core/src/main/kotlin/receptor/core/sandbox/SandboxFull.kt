package receptor.core.sandbox

import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

object SandboxFull {
    fun findRefusal(limit: SandboxLimit, read: SandboxUsageRead, owner: String): CommandFailure? = when (read) {
        is SandboxUsageRead.Answered -> if (limit.isFull(read.usage)) buildRefusal(owner) else null
        SandboxUsageRead.NeverAnswered -> null
        is SandboxUsageRead.StoppedAnswering -> buildUnansweredRefusal(owner)
    }

    fun buildRefusal(owner: String): CommandFailure =
        Reasons.fail(Reason.SANDBOX_FULL, "This agent's sandbox is full.", "Ask $owner to raise its limit, or to delete its sandbox, in Receptor.")

    fun buildUnansweredRefusal(owner: String): CommandFailure =
        Reasons.fail(
            Reason.SANDBOX_FULL,
            "This agent's sandbox didn't answer when Receptor checked its size.",
            "Try again in a moment. If it still fails, ask $owner to delete its sandbox in Receptor.",
        )
}

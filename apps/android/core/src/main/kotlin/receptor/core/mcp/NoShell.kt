package receptor.core.mcp

import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

object NoShell {
    const val BACKGROUND = "`background`"
    const val JOB = "`receptor job`"
    const val TRIGGER_RUN = "`receptor trigger add --run`"
    const val TRIGGER_SKIPPED = "its agent runs no code"
    private const val HINT = "This phone has no shell. Each exec runs one receptor command, with plain or quoted words."

    fun buildRefusal(what: String): CommandFailure = Reasons.fail(Reason.NO_SHELL, "$what can't be used here.", HINT)

    fun buildRefusalText(what: String): String = ToolRefusalText.build(buildRefusal(what))
}

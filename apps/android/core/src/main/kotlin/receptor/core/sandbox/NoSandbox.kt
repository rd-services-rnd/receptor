package receptor.core.sandbox

import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

object NoSandbox {
    const val TRIGGER_SKIPPED = "no sandbox is available for its agent"

    fun buildRefusal(owner: String, agent: String): CommandFailure =
        Reasons.fail(Reason.NO_SANDBOX, "No sandbox is available for $agent.", "$owner can check Settings → Modules in Receptor and install any missing sandbox APKs.")
}

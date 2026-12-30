package receptor.core.approval

import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

object OwnerRequestRefusals {
    fun buildDeclined(message: String): CommandFailure = Reasons.fail(Reason.DECLINED, message, "Carry on without it, and don't ask again for an hour.")

    fun buildBusy(): CommandFailure =
        Reasons.fail(Reason.BUSY, "Your last request is still waiting on the phone.", "Wait for an answer to it first.")
}

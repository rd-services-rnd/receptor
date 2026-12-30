package receptor.core.approval

import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons

object OwnerRequestRefusals {
    private const val CARRY_ON = "Carry on without it, and don't ask again for an hour."

    fun buildDeclined(message: String): CommandFailure = Reasons.fail(Reason.DECLINED, message, CARRY_ON)

    fun buildPaused(notAsked: String, ownWay: String): CommandFailure =
        Reasons.fail(Reason.DECLINED, "Your last request was turned down, so requests are paused for up to an hour. $notAsked", "$CARRY_ON $ownWay")

    fun buildBusy(): CommandFailure =
        Reasons.fail(Reason.BUSY, "Your last request is still waiting on the phone.", "Wait for an answer to it first.")
}

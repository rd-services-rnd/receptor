package app.receptor.broker.risk

import receptor.core.cli.Call
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.wire.Wire

object OwnScreenGuard {
    enum class Use(val detail: String) {
        READ("read Receptor's screen"),
        ACT("acted in Receptor"),
    }

    fun isOwnScreen(pkg: String, hasModuleApproval: (String) -> Boolean): Boolean =
        pkg in Wire.RECEPTOR_PACKAGES || hasModuleApproval(pkg)

    fun admit(
        call: Call,
        use: Use,
        isApprovalShowing: Boolean,
        owner: String,
        isOnForCallingAgent: (Risks.Switch) -> Boolean,
        recordUse: (Risks.Switch, String) -> Unit,
    ) {
        val admitting = requireOpen(isApprovalShowing, owner, isOnForCallingAgent)
        if (addUseToCall(call, admitting, use)) recordUse(admitting, use.detail)
    }

    fun requireOpen(isApprovalShowing: Boolean, owner: String, isOnForCallingAgent: (Risks.Switch) -> Boolean): Risks.Switch = when {
        isApprovalShowing && isOnForCallingAgent(Risks.Switch.SELF_APPROVE) -> Risks.Switch.SELF_APPROVE
        isOnForCallingAgent(Risks.Switch.SELF_SCREENS) -> Risks.Switch.SELF_SCREENS
        else -> throw Reasons.fail(Reason.HIDDEN, "Receptor's own screen is showing; it can't be read or touched.",
            "Wait until $owner has left Receptor, then try again.")
    }

    private fun addUseToCall(call: Call, admitting: Risks.Switch, use: Use): Boolean =
        call.extra.putIfAbsent("$USED_IN_CALL_PREFIX${admitting.id}:${use.name}", use.detail) == null

    private const val USED_IN_CALL_PREFIX = "own_screen_used:"
}

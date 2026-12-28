package app.receptor.broker.approval

import app.receptor.broker.ApprovalActivity
import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.Risks
import receptor.core.cli.Reason

object ApprovalGuard {
    private data class Screen(val activity: ApprovalActivity, val request: Approvals.Request?)
    @Volatile private var screen: Screen? = null

    val showing get() = screen != null

    fun show(activity: ApprovalActivity) {
        screen = Screen(activity, null)
    }

    fun showRequest(activity: ApprovalActivity, request: Approvals.Request?) {
        if (screen?.activity === activity) screen = Screen(activity, request)
    }

    fun hide(activity: ApprovalActivity) {
        if (screen?.activity === activity) screen = null
    }

    fun canAnswer(app: BrokerApp, connectionId: String): Boolean {
        val request = screen?.request ?: return false
        return request.connectionId == connectionId && app.approvals.find(request.id) === request &&
            System.currentTimeMillis() < request.endsAt && Risks.isOnForCallingAgent(Risks.Switch.SELF_APPROVE)
    }

    fun requireActAllowed(app: BrokerApp, connectionId: String) {
        if (showing && !canAnswer(app, connectionId)) {
            throw receptor.core.cli.Reasons.fail(Reason.BUSY, "A request is showing on the phone.")
        }
    }
}

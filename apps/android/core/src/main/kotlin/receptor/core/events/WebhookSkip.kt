package receptor.core.events

import receptor.core.policy.AgentSettings

enum class WebhookSkip(val reason: String) {
    READ_ONLY("its agent can only read"),
    BLOCKED_SITE("its site is blocked"),
    NOT_APPROVED("its agent must now ask before it sends, and this trigger was added without asking"),
    ;

    companion object {
        fun find(agent: AgentSettings?, site: WebhookSite, isOwnerApproved: Boolean): WebhookSkip? = when {
            agent?.canAct != true -> READ_ONLY
            site == WebhookSite.Blocked -> BLOCKED_SITE
            !isOwnerApproved && site.needsApproval(agent) -> NOT_APPROVED
            else -> null
        }
    }
}

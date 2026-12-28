package receptor.core.events

import receptor.core.cli.Outbound
import receptor.core.policy.AgentSettings
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import kotlin.test.Test
import kotlin.test.assertEquals

class WebhookSkipTest {
    private val unasked = AgentSettings(false, true, true, emptySet(), true, CodeAccess.OFFLINE, InternetAccess.OFF, emptySet())
    private val asking = unasked.copy(asking = setOf(Outbound.WEBHOOKS))
    private val askingEveryStep = unasked.copy(asksEveryStep = true, code = CodeAccess.NONE)
    private val allowed = WebhookSite.Allowed(null)

    @Test fun aWebhookAddedWithoutAskingStopsOnceItsAgentHasToAsk() {
        assertEquals(null, WebhookSkip.find(unasked, allowed, isOwnerApproved = false))
        assertEquals(WebhookSkip.NOT_APPROVED, WebhookSkip.find(asking, allowed, isOwnerApproved = false))
        assertEquals(WebhookSkip.NOT_APPROVED, WebhookSkip.find(askingEveryStep, allowed, isOwnerApproved = false))
        assertEquals(WebhookSkip.NOT_APPROVED, WebhookSkip.find(unasked, WebhookSite.NeedsOwner, isOwnerApproved = false))
    }

    @Test fun aWebhookTheOwnerApprovedKeepsSending() {
        for (agent in listOf(unasked, asking, askingEveryStep)) assertEquals(null, WebhookSkip.find(agent, allowed, isOwnerApproved = true))
        assertEquals(null, WebhookSkip.find(asking, WebhookSite.NeedsOwner, isOwnerApproved = true))
    }

    @Test fun approvalDoesNotCoverABlockedSiteOrAnAgentThatCanOnlyRead() {
        assertEquals(WebhookSkip.BLOCKED_SITE, WebhookSkip.find(unasked, WebhookSite.Blocked, isOwnerApproved = true))
        assertEquals(WebhookSkip.READ_ONLY, WebhookSkip.find(unasked.copy(canAct = false), allowed, isOwnerApproved = true))
        assertEquals(WebhookSkip.READ_ONLY, WebhookSkip.find(null, allowed, isOwnerApproved = true))
    }
}

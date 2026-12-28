package receptor.core.events

import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.policy.InternetAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class WebhookSiteTest {
    private fun site(text: String) = assertIs<SitePatternResult.Valid>(SitePattern.parse(text)).pattern

    private fun check(url: String, internet: InternetAccess = InternetAccess.ALLOWED_SITES) =
        WebhookSite.check(url, internet, allowedSites = listOf(site("hooks.example.com")), blockedSites = listOf(site("*.bad.example")))

    @Test fun aSiteTheOwnerAllowedIsAllowed() {
        assertEquals(WebhookSite.Allowed(site("hooks.example.com")), check("https://hooks.example.com/in?key=1"))
    }

    @Test fun aSiteTheOwnerHasNotAllowedNeedsTheOwner() {
        assertEquals(WebhookSite.NeedsOwner, check("https://attacker.example/?d=data"))
        assertEquals(WebhookSite.NeedsOwner, check("https://hooks.example.com:8443/in"))
    }

    @Test fun aBlockedSiteIsBlockedEvenWhenTheAgentsInternetIsOff() {
        assertEquals(WebhookSite.Blocked, check("https://a.bad.example/in"))
        assertEquals(WebhookSite.Blocked, check("https://a.bad.example/in", InternetAccess.OFF))
    }

    @Test fun anAgentThatMayUseAnySiteMaySendToAnySite() {
        assertEquals(WebhookSite.Allowed(null), check("https://attacker.example/in", InternetAccess.ANY_SITE))
    }

    @Test fun anAddressThatCannotBeReadIsBlocked() {
        assertEquals(WebhookSite.Blocked, check("https://exa mple/in"))
    }
}

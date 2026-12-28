package receptor.core.events

import receptor.core.cli.Outbound
import receptor.core.net.EgressDecision
import receptor.core.net.EgressVerdict
import receptor.core.net.SitePattern
import receptor.core.policy.AgentSettings
import receptor.core.policy.InternetAccess
import java.net.URI
import java.net.URISyntaxException

sealed interface WebhookSite {
    data class Allowed(val matched: SitePattern?) : WebhookSite

    data object NeedsOwner : WebhookSite

    data object Blocked : WebhookSite

    fun needsApproval(agent: AgentSettings): Boolean = this == NeedsOwner || Outbound.WEBHOOKS !in agent.sendsUnasked

    companion object {
        private const val HTTPS_PORT = 443

        fun check(url: String, internet: InternetAccess, allowedSites: List<SitePattern>, blockedSites: List<SitePattern>): WebhookSite {
            val target = parseTarget(url) ?: return Blocked
            val access = if (internet == InternetAccess.ANY_SITE) internet else InternetAccess.ALLOWED_SITES
            val port = if (target.port < 0) HTTPS_PORT else target.port
            return when (val verdict = EgressDecision.decide(access, allowedSites, blockedSites, target.host.orEmpty(), port)) {
                is EgressVerdict.Allowed -> Allowed(verdict.matched)
                is EgressVerdict.Ask -> NeedsOwner
                is EgressVerdict.Blocked -> Blocked
            }
        }

        private fun parseTarget(url: String): URI? = try {
            URI(url)
        } catch (_: URISyntaxException) {
            null
        }
    }
}

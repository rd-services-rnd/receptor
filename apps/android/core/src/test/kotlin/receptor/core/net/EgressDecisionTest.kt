package receptor.core.net

import receptor.core.policy.InternetAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EgressDecisionTest {
    private fun pattern(raw: String): SitePattern = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    @Test fun offAlwaysBlocksAndAnySiteAllowsValidTargets() {
        val allowed = listOf(pattern("api.github.com"))
        assertEquals(
            EgressVerdict.Blocked(EgressBlockReason.INTERNET_OFF),
            EgressDecision.decide(InternetAccess.OFF, allowed, emptyList(), "api.github.com", 443),
        )
        assertEquals(
            EgressVerdict.Allowed(matched = null),
            EgressDecision.decide(InternetAccess.ANY_SITE, emptyList(), listOf(pattern("example.com")), "example.com", 443),
        )
        assertEquals(
            EgressVerdict.Blocked(EgressBlockReason.INVALID_TARGET),
            EgressDecision.decide(InternetAccess.ANY_SITE, emptyList(), emptyList(), "bad host", 443),
        )
    }

    @Test fun allowedSitesChecksBlockedListBeforeAllowedListAndAsksForUnknownSites() {
        val allowed = listOf(pattern("*.example.com"), pattern("api.github.com"))
        val blocked = listOf(pattern("ads.example.com"), pattern("httpbin.org"))

        assertEquals(
            EgressVerdict.Allowed(pattern("api.github.com")),
            EgressDecision.decide(InternetAccess.ALLOWED_SITES, allowed, blocked, "api.github.com", 443),
        )
        assertEquals(
            EgressVerdict.Blocked(EgressBlockReason.ON_BLOCKED_LIST),
            EgressDecision.decide(InternetAccess.ALLOWED_SITES, allowed, blocked, "ads.example.com", 443),
        )
        assertEquals(
            EgressVerdict.Blocked(EgressBlockReason.ON_BLOCKED_LIST),
            EgressDecision.decide(InternetAccess.ALLOWED_SITES, allowed, blocked, "httpbin.org", 80),
        )
        assertEquals(
            EgressVerdict.Ask("news.ycombinator.com", 443, pattern("news.ycombinator.com")),
            EgressDecision.decide(InternetAccess.ALLOWED_SITES, allowed, blocked, "news.ycombinator.com", 443),
        )
        assertEquals(
            EgressVerdict.Ask("github.com", 22, pattern("github.com:22")),
            EgressDecision.decide(InternetAccess.ALLOWED_SITES, allowed, blocked, "github.com", 22),
        )
    }

    @Test fun tlsNameMustMatchTheAskedHostAndCannotBeOmittedForHostnames() {
        assertNull(EgressDecision.checkTlsName("api.github.com", TlsInspection.Parsed("API.GITHUB.COM")))
        assertEquals(EgressBlockReason.SNI_MISMATCH, EgressDecision.checkTlsName("example.com", TlsInspection.Parsed("httpbin.org")))
        assertEquals(EgressBlockReason.SNI_MISMATCH, EgressDecision.checkTlsName("example.com", TlsInspection.Parsed(null)))
        assertNull(EgressDecision.checkTlsName("1.1.1.1", TlsInspection.Parsed(null)))
        for (name in listOf("example.com", null)) {
            assertEquals(EgressBlockReason.SNI_MISMATCH, EgressDecision.checkTlsName("example.com", TlsInspection.Parsed(name, hidesServerName = true)))
        }
        assertEquals(EgressBlockReason.SNI_MISMATCH, EgressDecision.checkTlsName("1.1.1.1", TlsInspection.Parsed(null, hidesServerName = true)))
    }

    @Test fun httpHostHeaderMustMatchTheAskedHostAndPort() {
        assertNull(EgressDecision.checkHttpHost("example.com", 80, "example.com"))
        assertNull(EgressDecision.checkHttpHost("example.com", 8080, "example.com:8080"))
        assertEquals(EgressBlockReason.HOST_MISMATCH, EgressDecision.checkHttpHost("example.com", 80, "www.example.org"))
        assertEquals(EgressBlockReason.HOST_MISMATCH, EgressDecision.checkHttpHost("example.com", 80, "example.com:8080"))
        assertEquals(EgressBlockReason.HOST_MISMATCH, EgressDecision.checkHttpHost("example.com", 80, null))
        assertEquals(EgressBlockReason.HOST_MISMATCH, EgressDecision.checkHttpHost("example.com", 80, "*.example.com"))
    }

    @Test fun publicNamesCannotResolveToLoopbackLanOrTailnetAddresses() {
        val publicRule = pattern("api.github.com")
        val publicIp = byteArrayOf(140.toByte(), 82, 112, 6)
        val loopback = byteArrayOf(127, 0, 0, 1)
        val lan = byteArrayOf(192.toByte(), 168.toByte(), 1, 10)
        val tailnet = byteArrayOf(100, 64, 0, 5)
        val linkLocal = byteArrayOf(169.toByte(), 254.toByte(), 1, 1)

        assertTrue(EgressDecision.isAllowedAddress(publicRule, publicIp))
        assertFalse(EgressDecision.isAllowedAddress(publicRule, loopback))
        assertFalse(EgressDecision.isAllowedAddress(publicRule, lan))
        assertFalse(EgressDecision.isAllowedAddress(publicRule, tailnet))
        assertFalse(EgressDecision.isAllowedAddress(publicRule, linkLocal))

        val literalLan = pattern("192.168.1.10:8080")
        assertTrue(EgressDecision.isAllowedAddress(literalLan, lan))
        assertFalse(EgressDecision.isAllowedAddress(literalLan, loopback))

        val localName = pattern("build.local:8080")
        assertTrue(EgressDecision.isAllowedAddress(localName, lan))
        assertTrue(EgressDecision.isAllowedAddress(localName, tailnet))
        assertFalse(EgressDecision.isAllowedAddress(localName, loopback))
        assertFalse(EgressDecision.isAllowedAddress(localName, linkLocal))
    }
}

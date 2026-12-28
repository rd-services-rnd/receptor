package receptor.core.audit

import receptor.core.Clock
import receptor.core.activity.Fix
import receptor.core.activity.findSiteFix
import receptor.core.net.EgressBlockReason
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetAuditDetailTest {
    @Test fun netReachedCapsAtTwentyHostsAndCountsOverflow() {
        val hosts = (1..25).map { NetReachedHost("h$it.example.com", it * 10L, it * 100L) }
        val detail = NetReachedDetail.build(hosts, extraMore = 2, cmd = "curl -sS https://h1.example.com")
        assertEquals(20, detail.hosts.size)
        assertEquals(7, detail.more)
        val failures = mutableListOf<String>()
        assertEquals(detail, NetReachedDetail.parse(detail.toJson()) { failures += it })
        assertEquals(emptyList(), failures)
    }

    @Test fun longSiteNamesLeaveAReadableAuditEntryAndKeepTheTotal() {
        val label = "a".repeat(63)
        val hosts = (1..20).map { NetReachedHost("h$it.$label.$label.$label.example", 1, 2) }
        val detail = NetReachedDetail.build(hosts, extraMore = 3, cmd = "\\".repeat(200))
        val log = AuditLog(MemoryAuditStore(), Clock { 1 })
        val recorded = log.record("agent", AuditAction.NET_REACHED, detail.toJson())

        val parsed = assertNotNull(NetReachedDetail.parse(recorded.detail) { error(it) })
        assertTrue(parsed.hosts.isNotEmpty())
        assertEquals(hosts.take(parsed.hosts.size), parsed.hosts)
        assertEquals(23, parsed.hosts.size + parsed.more)
        assertEquals(detail.cmd, parsed.cmd)
    }

    @Test fun aReportNamesEverySiteReachedHoweverManyWereBlocked() {
        val label = "b".repeat(63)
        val blocked = (1..NetReachedDetail.MAX_HOSTS + 2).map {
            NetBlockedDetail.build("blocked$it.example", 443, EgressBlockReason.NOT_ALLOWED)
        }
        val reached = (1..45).map { NetReachedHost("h$it.$label.$label.$label.example", 10, 20) }
        val report = BoundedNetReport.build(blocked, reached, cmd = "\\".repeat(200))
        assertEquals(blocked.take(NetReachedDetail.MAX_HOSTS), report.blocked)

        val log = AuditLog(MemoryAuditStore(), Clock { 1 })
        val stored = report.reached.map { detail ->
            assertNotNull(NetReachedDetail.parse(log.record("agent", AuditAction.NET_REACHED, detail.toJson()).detail) { error(it) })
        }
        assertEquals(reached, stored.flatMap { it.hosts })
        assertEquals(0, stored.sumOf { it.more })
    }

    @Test fun aReportCountsTheSitesItsSenderDidNotName() {
        assertEquals(emptyList(), BoundedNetReport.build(emptyList(), reached = emptyList()).reached)
        val reached = listOf(NetReachedHost("allowed.example", 10, 20))
        val report = BoundedNetReport.build(emptyList(), reached, reachedMore = 3)
        assertEquals(reached, report.reached.flatMap { it.hosts })
        assertEquals(3, report.reached.sumOf { it.more })
    }

    @Test fun netBlockedRoundTripsAndOffersAllowFixOnlyWhenActionableAndNotAlreadyAllowed() {
        val detail = NetBlockedDetail.build("httpbin.org", 443, EgressBlockReason.NOT_ALLOWED, tries = 4, cmd = "curl https://httpbin.org")
        val parsed = NetBlockedDetail.parse(detail.toJson()) {}
        assertEquals(detail, parsed)
        assertEquals(EgressBlockReason.NOT_ALLOWED, parsed?.parsedReason)
        val suggested = parsed?.suggestedPattern
        assertEquals("httpbin.org", suggested?.canonical)

        assertEquals(Fix.AllowSite(suggested!!), findSiteFix(suggested, EgressBlockReason.NOT_ALLOWED, emptyList()))
        val alreadyAllowed = listOf((SitePattern.parse("httpbin.org") as SitePatternResult.Valid).pattern)
        assertNull(findSiteFix(suggested, EgressBlockReason.NOT_ALLOWED, alreadyAllowed))
        assertNull(findSiteFix(suggested, EgressBlockReason.SNI_MISMATCH, emptyList()))
        assertNull(findSiteFix(suggested, EgressBlockReason.DISALLOWED_ADDRESS, emptyList()))
    }
}

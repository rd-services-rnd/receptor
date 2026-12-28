package receptor.core.net

import receptor.core.policy.InternetAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StarterSiteTest {
    private fun pattern(raw: String) = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    private val allStarterPatterns = StarterSite.entries.flatMap { it.patterns }

    private fun assertReaches(site: StarterSite, vararg hosts: String) {
        assertEquals(hosts.toList(), site.patterns.map { it.canonical }, site.name)
        site.patterns.forEach { host ->
            assertEquals(host, parseStarterSiteHost(host.canonical), host.canonical)
            assertFalse(host.isWildcard, host.canonical)
            assertFalse(host.isIpLiteral, host.canonical)
            assertFalse(host.isLocalOrTailnetName, host.canonical)
            assertFalse(host.isSharedHostingDomain, host.canonical)
            assertNull(host.port, host.canonical)
        }
    }

    @Test fun wikipediaReachesEnglishWikipedia() = assertReaches(StarterSite.WIKIPEDIA, "en.wikipedia.org")

    @Test fun weatherForecastsReachTheOpenMeteoForecastApi() = assertReaches(StarterSite.WEATHER_FORECASTS, "api.open-meteo.com")

    @Test fun gitHubApiReachesOnlyTheApiHost() = assertReaches(StarterSite.GITHUB_API, "api.github.com")

    @Test fun pythonPackagesReachTheIndexAndTheHostPipDownloadsFilesFrom() =
        assertReaches(StarterSite.PYTHON_PACKAGES, "pypi.org", "files.pythonhosted.org")

    @Test fun npmPackagesReachTheRegistryThatServesMetadataAndTarballs() = assertReaches(StarterSite.NPM_PACKAGES, "registry.npmjs.org")

    @Test fun noHostBelongsToTwoStarterSites() {
        val hosts = StarterSite.entries.flatMap { site -> site.patterns.map { it.canonical } }
        assertEquals(hosts.distinct(), hosts)
    }

    @Test fun theHostGuardsRefuseWildcardsAddressesLocalNamesSharedHostingPortsAndInvalidHosts() {
        listOf("*.example.com", "93.184.216.34", "printer.local", "someone.github.io", "example.com:8080", "https://example.com").forEach { host ->
            assertFailsWith<IllegalArgumentException>(host) { parseStarterSiteHost(host) }
        }
    }

    @Test fun aSiteIsAvailableUntilEveryHostIsAllowed() {
        val python = StarterSite.PYTHON_PACKAGES
        assertEquals(StarterSiteState.AVAILABLE, python.toState(allowed = emptyList(), blocked = emptyList()))
        assertEquals(StarterSiteState.AVAILABLE, python.toState(allowed = listOf(pattern("pypi.org")), blocked = emptyList()))
        assertEquals(
            StarterSiteState.ALLOWED,
            python.toState(allowed = listOf(pattern("files.pythonhosted.org"), pattern("PyPI.org")), blocked = emptyList()),
        )
    }

    @Test fun aSiteIsBlockedWhenABlockedRuleCoversAnyOfItsHosts() {
        val python = StarterSite.PYTHON_PACKAGES
        val allowedBoth = listOf(pattern("pypi.org"), pattern("files.pythonhosted.org"))
        assertEquals(StarterSiteState.BLOCKED, python.toState(allowed = emptyList(), blocked = listOf(pattern("pypi.org"))))
        assertEquals(StarterSiteState.BLOCKED, python.toState(allowed = allowedBoth, blocked = listOf(pattern("files.pythonhosted.org"))))
        assertEquals(StarterSiteState.BLOCKED, python.toState(allowed = emptyList(), blocked = listOf(pattern("*.pythonhosted.org"))))
        assertEquals(StarterSiteState.BLOCKED, python.toState(allowed = emptyList(), blocked = listOf(pattern("pypi.org:443"))))
        assertEquals(StarterSiteState.AVAILABLE, python.toState(allowed = emptyList(), blocked = listOf(pattern("pypi.org:8443"))))
        assertEquals(StarterSiteState.AVAILABLE, python.toState(allowed = emptyList(), blocked = listOf(pattern("test.pypi.org"))))
    }

    @Test fun suggestedSitesAreAvailableUntilEachOneIsAllowedOrBlocked() {
        val npm = StarterSite.NPM_PACKAGES.patterns
        assertTrue(StarterSite.hasAvailable(allowed = emptyList(), blocked = emptyList()))
        assertFalse(StarterSite.hasAvailable(allowed = allStarterPatterns, blocked = emptyList()))
        assertFalse(StarterSite.hasAvailable(allowed = allStarterPatterns - npm.toSet(), blocked = npm))
    }

    @Test fun suggestedSitesAreOfferedOnlyToAllowedSitesInternetWhileNoSiteIsAllowed() {
        assertTrue(StarterSite.shouldOffer(InternetAccess.ALLOWED_SITES, allowed = emptyList(), blocked = emptyList()))
        assertTrue(StarterSite.shouldOffer(InternetAccess.ALLOWED_SITES, allowed = emptyList(), blocked = StarterSite.NPM_PACKAGES.patterns))
        assertFalse(StarterSite.shouldOffer(InternetAccess.OFF, allowed = emptyList(), blocked = emptyList()))
        assertFalse(StarterSite.shouldOffer(InternetAccess.ANY_SITE, allowed = emptyList(), blocked = emptyList()))
        assertFalse(StarterSite.shouldOffer(InternetAccess.ALLOWED_SITES, allowed = listOf(pattern("docs.python.org")), blocked = emptyList()))
        assertFalse(StarterSite.shouldOffer(InternetAccess.ALLOWED_SITES, allowed = emptyList(), blocked = allStarterPatterns))
    }
}

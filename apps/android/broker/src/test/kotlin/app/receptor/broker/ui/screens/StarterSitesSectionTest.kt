package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.ui.toAllowSitesPrompt
import app.receptor.broker.ui.toCountedStringId
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.net.StarterSite
import receptor.core.net.StarterSiteState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.agent.StarterSitesSelection
import app.receptor.broker.ui.screens.agent.toAllowSitesButtonLabel
import app.receptor.broker.ui.screens.agent.toStarterSiteLabel
import app.receptor.broker.ui.screens.agent.toStarterSiteSubtitle

class StarterSitesSectionTest {
    private fun pattern(raw: String) = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    private val allStarterPatterns = StarterSite.entries.flatMap { it.patterns }

    private val getText: (Int, List<Any>) -> String = { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    @Test
    fun `a blocked suggested site shows as blocked and stays off even when selected`() {
        val rows = StarterSitesSelection.listRows(
            selected = setOf(StarterSite.PYTHON_PACKAGES, StarterSite.WIKIPEDIA),
            allowed = emptyList(),
            blocked = listOf(pattern("files.pythonhosted.org")),
        )
        val python = rows.single { it.site == StarterSite.PYTHON_PACKAGES }
        assertEquals(StarterSiteState.BLOCKED, python.state)
        assertFalse(python.isOn)
        assertFalse(python.canToggle)
        assertEquals("pypi.org, files.pythonhosted.org · Blocked", toStarterSiteSubtitle(python, getText))

        val wikipedia = rows.single { it.site == StarterSite.WIKIPEDIA }
        assertTrue(wikipedia.isOn)
        assertTrue(wikipedia.canToggle)
        assertEquals("en.wikipedia.org", toStarterSiteSubtitle(wikipedia, getText))
    }

    @Test
    fun `an allowed suggested site shows as allowed and stays on`() {
        val rows = StarterSitesSelection.listRows(selected = emptySet(), allowed = StarterSite.GITHUB_API.patterns, blocked = emptyList())
        val github = rows.single { it.site == StarterSite.GITHUB_API }
        assertEquals(StarterSiteState.ALLOWED, github.state)
        assertTrue(github.isOn)
        assertFalse(github.canToggle)
        assertEquals("api.github.com · Allowed", toStarterSiteSubtitle(github, getText))
        assertEquals(StarterSite.entries, rows.map { it.site })
    }

    @Test
    fun `a blocked suggested site is never among the sites to allow`() {
        val toAllow = StarterSitesSelection.toSitesToAllow(
            selected = StarterSite.entries.toSet(),
            allowed = emptyList(),
            blocked = listOf(pattern("*.pythonhosted.org")),
        )
        assertEquals(allStarterPatterns - StarterSite.PYTHON_PACKAGES.patterns.toSet(), toAllow.patterns)
        assertEquals(StarterSite.entries - StarterSite.PYTHON_PACKAGES, toAllow.sites)
    }

    @Test
    fun `sites to allow keep the list order, include every host of a site and skip hosts already allowed`() {
        val toAllow = StarterSitesSelection.toSitesToAllow(
            selected = setOf(StarterSite.PYTHON_PACKAGES, StarterSite.GITHUB_API),
            allowed = listOf(pattern("pypi.org")),
            blocked = emptyList(),
        )
        assertEquals(listOf(pattern("api.github.com"), pattern("files.pythonhosted.org")), toAllow.patterns)
        assertEquals(listOf(StarterSite.GITHUB_API, StarterSite.PYTHON_PACKAGES), toAllow.sites)
    }

    @Test
    fun `the count of sites to allow counts the chosen suggested sites, not their hosts`() {
        val toAllow = StarterSitesSelection.toSitesToAllow(
            selected = setOf(StarterSite.WIKIPEDIA, StarterSite.PYTHON_PACKAGES),
            allowed = emptyList(),
            blocked = emptyList(),
        )
        assertEquals(2, toAllow.siteCount)
        assertEquals(3, toAllow.patterns.size)
    }

    @Test
    fun `chosen suggested sites that are already allowed or blocked are not counted`() {
        val toAllow = StarterSitesSelection.toSitesToAllow(
            selected = StarterSite.entries.toSet(),
            allowed = StarterSite.GITHUB_API.patterns + pattern("pypi.org"),
            blocked = StarterSite.NPM_PACKAGES.patterns,
        )
        assertEquals(listOf(StarterSite.WIKIPEDIA, StarterSite.WEATHER_FORECASTS, StarterSite.PYTHON_PACKAGES), toAllow.sites)
        assertEquals(3, toAllow.siteCount)
    }

    @Test
    fun `nothing is counted when every chosen suggested site is already allowed`() {
        val toAllow = StarterSitesSelection.toSitesToAllow(
            selected = setOf(StarterSite.PYTHON_PACKAGES),
            allowed = StarterSite.PYTHON_PACKAGES.patterns,
            blocked = emptyList(),
        )
        assertEquals(0, toAllow.siteCount)
        assertEquals(emptyList(), toAllow.patterns)
    }

    @Test
    fun `each suggested site has its own label`() {
        assertEquals(
            listOf("Wikipedia", "Weather forecasts", "GitHub API", "Python packages", "npm packages"),
            StarterSite.entries.map { StringsXml.getText(toStarterSiteLabel(it)) },
        )
        assertEquals("Blocked", StringsXml.getText(R.string.sites_blocked))
    }

    private fun toPrompt(selected: Set<StarterSite>, allowed: List<SitePattern> = emptyList()): String = toAllowSitesPrompt(
        toAllow = StarterSitesSelection.toSitesToAllow(selected, allowed, blocked = emptyList()),
        getSingle = { StringsXml.getText(R.string.sites_allow_ask).format(it.canonical) },
        getMany = { StringsXml.getText(toCountedStringId(R.string.sites_allow_many_ask_one, R.string.sites_allow_many_ask_other, it)).format(it) },
    )

    private fun toButtonLabel(selected: Set<StarterSite>): String = toAllowSitesButtonLabel(
        count = StarterSitesSelection.toSitesToAllow(selected, allowed = emptyList(), blocked = emptyList()).siteCount,
        getNone = { StringsXml.getText(R.string.sites_allow_count_none) },
        getCounted = { StringsXml.getText(toCountedStringId(R.string.sites_allow_count_one, R.string.sites_allow_count_other, it)).format(it) },
    )

    @Test
    fun `the prompt names the host of one chosen site with one host`() {
        assertEquals("Allow en.wikipedia.org?", toPrompt(setOf(StarterSite.WIKIPEDIA)))
    }

    @Test
    fun `the prompt counts the chosen sites and never names one host of a site with two`() {
        assertEquals("Allow 1 site?", toPrompt(setOf(StarterSite.PYTHON_PACKAGES)))
        assertEquals("Allow 1 site?", toPrompt(setOf(StarterSite.PYTHON_PACKAGES), allowed = listOf(pattern("pypi.org"))))
        assertEquals("Allow 2 sites?", toPrompt(setOf(StarterSite.WIKIPEDIA, StarterSite.PYTHON_PACKAGES)))
    }

    @Test
    fun `the button counts the chosen sites, not their hosts`() {
        assertEquals("Allow sites", toButtonLabel(emptySet()))
        assertEquals("Allow 1 site", toButtonLabel(setOf(StarterSite.PYTHON_PACKAGES)))
        assertEquals("Allow 2 sites", toButtonLabel(setOf(StarterSite.WIKIPEDIA, StarterSite.PYTHON_PACKAGES)))
    }
}

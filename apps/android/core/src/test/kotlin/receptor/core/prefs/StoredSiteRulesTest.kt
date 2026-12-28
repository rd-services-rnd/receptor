package receptor.core.prefs

import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredSiteRulesTest {
    private fun pattern(raw: String) = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    @Test fun roundTripsCanonicalSitePatternsAndDeduplicates() {
        val list = listOf(pattern("API.GitHub.com"), pattern("*.wikipedia.org"), pattern("build.local:8080"), pattern("api.github.com"))
        val stored = StoredSiteRules.toStored(list)
        assertEquals("""["api.github.com","*.wikipedia.org","build.local:8080"]""", stored)
        val failures = mutableListOf<String>()
        assertEquals(list.take(3), StoredSiteRules.parse(stored) { failures += it })
        assertEquals(emptyList(), failures)
    }

    @Test fun invalidStoredEntriesAreRecordedAndDropped() {
        val failures = mutableListOf<String>()
        assertEquals(emptyList(), StoredSiteRules.parse(null) { failures += it })
        assertEquals(emptyList(), failures)
        assertEquals(listOf(pattern("api.github.com")), StoredSiteRules.parse("""["api.github.com","https://bad.com","*"]""") { failures += it })
        assertEquals(listOf("Invalid site pattern in stored list"), failures)
        assertEquals(emptyList(), StoredSiteRules.parse("{not-an-array") { failures += it })
        assertEquals(listOf("Invalid site pattern in stored list", "Invalid stored site list"), failures)
    }
}

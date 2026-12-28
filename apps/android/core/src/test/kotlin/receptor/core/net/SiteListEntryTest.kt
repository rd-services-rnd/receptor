package receptor.core.net

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SiteListEntryTest {
    private fun pattern(raw: String) = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    private val example = pattern("example.com")

    @Test fun aSiteIsFoundByItsCanonicalForm() {
        assertTrue(SiteListEntry.has(listOf(pattern("EXAMPLE.com")), example))
        assertFalse(SiteListEntry.has(listOf(pattern("*.example.com")), example))
        assertFalse(SiteListEntry.has(listOf(pattern("example.com:8080")), example))
        assertFalse(SiteListEntry.has(emptyList(), example))
    }

    @Test fun addingASiteThatIsAllowedAndNotBlockedChangesNothing() {
        assertTrue(SiteListEntry.isAlreadyAllowed(listOf(example), emptyList(), example))
        assertFalse(SiteListEntry.isAlreadyAllowed(emptyList(), emptyList(), example))
        assertFalse(SiteListEntry.isAlreadyAllowed(listOf(example), listOf(example), example))
        assertFalse(SiteListEntry.isAlreadyAllowed(emptyList(), listOf(example), example))
    }

    @Test fun blockingASiteThatIsBlockedAndNotAllowedChangesNothing() {
        assertTrue(SiteListEntry.isAlreadyBlocked(emptyList(), listOf(example), example))
        assertFalse(SiteListEntry.isAlreadyBlocked(emptyList(), emptyList(), example))
        assertFalse(SiteListEntry.isAlreadyBlocked(listOf(example), listOf(example), example))
        assertFalse(SiteListEntry.isAlreadyBlocked(listOf(example), emptyList(), example))
    }
}

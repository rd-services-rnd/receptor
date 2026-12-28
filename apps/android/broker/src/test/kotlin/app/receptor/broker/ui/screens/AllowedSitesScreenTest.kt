package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.uikit.sheet.SheetAction
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.R
import app.receptor.broker.ui.screens.abilities.toRemoveAllowedLine
import app.receptor.broker.ui.screens.abilities.toUnblockKind
import app.receptor.broker.ui.screens.abilities.toUnblockLine

class AllowedSitesScreenTest {
    private fun pattern(raw: String) = (SitePattern.parse(raw) as SitePatternResult.Valid).pattern

    @Test fun unblockingASiteUnderAnAllowedRuleAsksForTheFingerprint() {
        assertEquals(SheetAction.Kind.FINGERPRINT, toUnblockKind(listOf(pattern("*.example.com")), pattern("ads.example.com")))
    }

    @Test fun unblockingASiteNoAllowedRuleCoversNeedsNoFingerprint() {
        assertEquals(SheetAction.Kind.PLAIN, toUnblockKind(listOf(pattern("example.com")), pattern("ads.other.com")))
        assertEquals(SheetAction.Kind.PLAIN, toUnblockKind(emptyList(), pattern("ads.example.com")))
    }

    @Test fun addingASiteThatIsAlreadyThereSaysSo() {
        assertEquals("This site is already allowed.", StringsXml.getText(R.string.sites_error_already_allowed))
        assertEquals("This site is already blocked.", StringsXml.getText(R.string.sites_error_already_blocked))
    }

    @Test
    fun `removing an allowed site says when another allowed site still covers it`() {
        val wildcard = pattern("*.example.com")
        val exact = pattern("api.example.com")
        assertEquals(R.string.sites_remove_still_covered, toRemoveAllowedLine(listOf(wildcard, exact), exact))
        assertEquals(R.string.sites_asks_first, toRemoveAllowedLine(listOf(exact, pattern("example.org")), exact))
    }

    @Test
    fun `unblocking says when an allowed site lets code use it without asking`() {
        assertEquals(R.string.sites_unblock_no_asking, toUnblockLine(listOf(pattern("*.example.com")), pattern("ads.example.com")))
        assertEquals(R.string.sites_asks_first, toUnblockLine(emptyList(), pattern("ads.example.com")))
    }
}

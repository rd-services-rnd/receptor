package app.receptor.broker

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AllowedSitesCopyTest {
    @Test fun removingASiteNamesTheListItLeavesAndUsesTheSameAction() {
        val host = "*.example.net"
        assertEquals("Remove $host from allowed sites?", StringsXml.getText(R.string.sites_remove_title).format(host))
        assertEquals("Remove $host from blocked sites?", StringsXml.getText(R.string.sites_unblock_title).format(host))
        assertEquals("Remove", StringsXml.getText(R.string.sites_remove_action))
        assertFalse("sites_remove_line" in StringsXml.texts)
        assertFalse("sites_unblock_line" in StringsXml.texts)
        assertFalse("sites_unblock_action" in StringsXml.texts)
    }

    @Test fun theSiteFormExplainsTheDefaultPortsAndThePageLeadsWithTheScope() {
        assertEquals("Without a port, a site covers ports 80 and 443.", StringsXml.getText(R.string.sites_default_ports))
        assertFalse("sites_intro" in StringsXml.texts)
    }

    @Test fun theAllowedSitesChoiceSaysBlockedSitesAreNotAskedAbout() {
        assertEquals("No sites yet. Asks you about any site you haven't blocked.", StringsXml.getText(R.string.sandbox_internet_allowed_empty))
        assertEquals("3 sites. Asks you about any other site you haven't blocked.", StringsXml.getText(R.string.sandbox_internet_allowed_other).format(3))
        assertFalse("sandbox_internet_sheet_lead" in StringsXml.texts)
    }

    @Test fun theAppWarnsWhereASiteIsAllowedAndTheSecurityPageStatesTheLimit() {
        assertEquals("Code can send data to allowed sites.", StringsXml.getText(R.string.sites_send_warning))
        assertFalse("sites_scope" in StringsXml.texts)
        val securityPage = File("../../../site/src/pages/security.html").readText()
        assertTrue("Once a site is allowed, Receptor doesn't check what code sends to it." in securityPage)
    }
}

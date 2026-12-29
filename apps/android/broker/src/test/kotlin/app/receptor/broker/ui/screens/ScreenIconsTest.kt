package app.receptor.broker.ui.screens

import app.receptor.broker.BrokerSourceTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScreenIconsTest {
    private fun linesWith(fileName: String, text: String): List<String> {
        val lines = BrokerSourceTree.get(fileName).readLines().filter { text in it }
        assertTrue(lines.isNotEmpty(), "$fileName should mention $text")
        return lines
    }

    @Test fun `a set-up page shows no mark beside its title`() {
        assertEquals(emptyList(), BrokerSourceTree.get("SetupPage.kt").readLines().filter { "Mark(" in it })
    }

    @Test fun `add a site only opens a sheet, so it carries no fingerprint`() {
        assertEquals(emptyList(), linesWith("AllowedSitesScreen.kt", "R.string.sites_add)").filter { "fingerprint" in it })
    }

    @Test fun `verify the log shows no tick before it runs`() {
        assertEquals(emptyList(), linesWith("Activity.kt", "R.string.activity_check_log_now").filter { "icon =" in it })
    }

    @Test fun `each contact row is its name and number, with no generic person icon`() {
        assertEquals(emptyList(), BrokerSourceTree.get("People.kt").readLines().filter { "Glyphs.person" in it })
    }
}

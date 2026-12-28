package app.receptor.broker.ui

import app.receptor.broker.BrokerSourceTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SheetSurfacesTest {
    private fun bannerLines(path: String): List<String> = BrokerSourceTree.get(path).readLines().filter { "Banner(" in it }.map { it.trim() }

    @Test fun `a warning inside a sheet sits on the sheet with no rounded banner`() {
        listOf("AllowedSitesScreen.kt", "StarterSitesSection.kt", "SandboxSheets.kt").forEach { path ->
            assertEquals(emptyList(), bannerLines(path), path)
        }
        assertEquals(
            listOf("Banner(stringResource(toNoSandboxText(notice.code)), icon = Glyphs.warning)"),
            bannerLines("MoveUpSheet.kt"),
        )
    }

    @Test fun `the risky turn-on sheet is a confirm sheet with theme spacing`() {
        val sheet = BrokerSourceTree.get("RiskTurnOnSheet.kt").readText().substringAfter(") {")
        assertTrue("ConfirmSheet(" in sheet)
        assertFalse(Regex("""(?<!Confirm)Sheet\(""").containsMatchIn(sheet))
        assertTrue("modules_pin_setup" in sheet)
        assertFalse(Regex("""\d+\.dp""").containsMatchIn(sheet))
    }
}

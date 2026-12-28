package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import receptor.core.policy.InternetAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.agent.needsInternetSecondSheet
import app.receptor.broker.ui.screens.agent.showsAnySiteWarning
import app.receptor.broker.ui.screens.agent.toInternetSaveText

class SandboxInternetSheetTest {
    @Test fun `picking Any site switches the sheet action to Turn on internet`() {
        assertEquals("Turn on internet", StringsXml.getText(toInternetSaveText(InternetAccess.OFF, InternetAccess.ANY_SITE)))
        assertEquals("Turn on internet", StringsXml.getText(toInternetSaveText(InternetAccess.ALLOWED_SITES, InternetAccess.ANY_SITE)))
        assertEquals("Save", StringsXml.getText(toInternetSaveText(InternetAccess.OFF, InternetAccess.ALLOWED_SITES)))
        assertEquals("Save", StringsXml.getText(toInternetSaveText(InternetAccess.ANY_SITE, InternetAccess.ANY_SITE)))
    }

    @Test fun `choosing Any site shows its warning in place and skips the second internet sheet`() {
        for (current in listOf(InternetAccess.OFF, InternetAccess.ALLOWED_SITES)) {
            assertTrue(showsAnySiteWarning(current, InternetAccess.ANY_SITE), current.name)
            assertFalse(needsInternetSecondSheet(current, InternetAccess.ANY_SITE), current.name)
        }
        assertFalse(showsAnySiteWarning(InternetAccess.ANY_SITE, InternetAccess.ANY_SITE))
        assertFalse(showsAnySiteWarning(InternetAccess.OFF, InternetAccess.ALLOWED_SITES))
        assertTrue(needsInternetSecondSheet(InternetAccess.OFF, InternetAccess.ALLOWED_SITES))
        assertTrue(needsInternetSecondSheet(InternetAccess.ANY_SITE, InternetAccess.OFF))
    }
}

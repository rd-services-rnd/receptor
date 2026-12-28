package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals

class HiddenAppsTextTest {
    @Test
    fun `with full access on the screen says the agents the owner allows can work in hidden apps`() {
        assertEquals("Agents you allow can use apps you hide here.", StringsXml.getText(R.string.abilities_apps_full_access))
    }

    @Test fun setupOffersTheOwnerAChoice() {
        assertEquals("Choose apps to hide", StringsXml.getText(R.string.setup_hide_apps))
    }
}

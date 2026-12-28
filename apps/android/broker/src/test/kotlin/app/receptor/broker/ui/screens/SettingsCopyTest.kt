package app.receptor.broker.ui.screens

import app.receptor.broker.ui.screens.settings.toText
import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.update.InstallSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsCopyTest {
    @Test fun `the version page leaves build details to About`() {
        val updates = BrokerSourceTree.get("UpdatesScreen.kt").readText()
        assertEquals(emptyList(), listOf("commit", "branch", "built").filter { "it.$it" in updates })
        assertTrue("settings_commit" in BrokerSourceTree.get("AboutScreen.kt").readText())
    }

    @Test fun `the version page says Receptor stays quiet about new versions and links to receptor sh`() {
        assertEquals(
            "You have Receptor 0.3.1410. Receptor doesn't tell you about new versions. You can find the latest one on receptor.sh.",
            StringsXml.getText(R.string.settings_updates_manual).format("0.3.1410"),
        )
        assertEquals("Open receptor.sh", StringsXml.getText(R.string.settings_open_install_page))
        val updates = BrokerSourceTree.get("UpdatesScreen.kt").readText()
        assertTrue("app.installSource.receptorPage" in updates)
    }

    @Test fun `an app from Google Play says new versions come from Google Play and opens Google Play`() {
        val text = InstallSource.GOOGLE_PLAY.toText()
        assertEquals("You have Receptor 0.3.1410. New versions come from Google Play.", StringsXml.getText(text.manual).format("0.3.1410"))
        assertEquals("Open Google Play", StringsXml.getText(text.openPage))
        assertEquals("If an update stops Receptor opening, check Google Play for a newer version.", StringsXml.getText(text.ifUpdateBreaks))
    }

    @Test fun `a sideloaded app keeps the receptor sh update text`() {
        val text = InstallSource.RECEPTOR_SH.toText()
        assertEquals(listOf(R.string.settings_updates_manual, R.string.settings_open_install_page, R.string.settings_if_update_breaks), listOf(text.manual, text.openPage, text.ifUpdateBreaks))
    }

    @Test fun `the name editor says what happens when the name is left blank`() {
        assertEquals("If you leave it blank, agents call you “the owner”.", StringsXml.getText(R.string.settings_name_explained))
    }

    @Test fun `the Tailscale page offers its address to other apps without naming the protocol`() {
        assertEquals("For another app, use this address:", StringsXml.getText(R.string.connect_other_client))
    }
}

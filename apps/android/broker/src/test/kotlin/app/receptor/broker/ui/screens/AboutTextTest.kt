package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import app.receptor.broker.ui.screens.settings.AccountLink
import app.receptor.broker.ui.screens.settings.HEALTH_PRIVACY_LINES

class AboutTextTest {
    @Test fun `deletion goes to the public account page`() {
        assertEquals("https://receptor.sh/account/delete", AccountLink.DELETE.url)
        assertEquals("Delete account", StringsXml.getText(AccountLink.DELETE.label))
    }

    @Test fun `the legal links open the published policies`() {
        assertEquals("https://receptor.sh/privacy", AccountLink.PRIVACY.url)
        assertEquals("https://receptor.sh/terms", AccountLink.TERMS.url)
    }

    @Test fun `help opens the public help pages`() {
        assertEquals("https://docs.receptor.sh", AccountLink.HELP.url)
        assertEquals("Help", StringsXml.getText(AccountLink.HELP.label))
    }

    @Test fun `the Health Connect page says what is chosen, where health data goes and how it is used`() {
        assertEquals("How Receptor uses your health data", StringsXml.getText(R.string.privacy_health_title))
        assertEquals(
            listOf(
                "Agents can read or change only the kinds of health data you choose. You can change that in Receptor or in Health Connect.",
                "What an agent reads goes to its AI service. With a Receptor address, it passes through Receptor's servers. We don't store it.",
                "We never sell health data or use it for ads.",
            ),
            HEALTH_PRIVACY_LINES.map(StringsXml::getText),
        )
    }

    @Test fun `About leaves data use and limits to the Privacy Policy and the help pages`() {
        listOf("settings_about_data", "settings_about_intro", "settings_known_limits", "settings_limit_words").forEach { assertFalse(it in StringsXml.texts, it) }
    }
}

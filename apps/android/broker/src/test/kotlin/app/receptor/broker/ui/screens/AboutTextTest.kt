package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import app.receptor.broker.ui.screens.settings.ABOUT_DATA_LINES
import app.receptor.broker.ui.screens.settings.AccountLink
import app.receptor.broker.ui.screens.settings.HEALTH_LEAD_LINES

class AboutTextTest {
    private val healthPage = (HEALTH_LEAD_LINES + ABOUT_DATA_LINES).map(StringsXml::getText)

    @Test fun `deletion goes to the public account page`() {
        assertEquals("https://receptor.sh/account/delete", AccountLink.DELETE.url)
        assertEquals("Delete account", StringsXml.getText(AccountLink.DELETE.label))
    }

    @Test fun `the legal links open the published policies`() {
        assertEquals("https://receptor.sh/privacy", AccountLink.PRIVACY.url)
        assertEquals("https://receptor.sh/terms", AccountLink.TERMS.url)
    }

    @Test fun `the Health Connect page leads with the health choice`() {
        assertEquals(
            listOf(
                "Receptor lets an AI agent you connected use this phone.",
                "Agents can read or change only the kinds of health data you choose. You can change that in Receptor or in Health Connect.",
                "We never sell health data or use it for ads.",
            ),
            HEALTH_LEAD_LINES.map(StringsXml::getText),
        )
    }

    @Test fun `the Health Connect page keeps triggers and agents' own programs as limits`() {
        assertTrue(StringsXml.getText(R.string.settings_about_data_triggers) in healthPage)
        assertTrue(StringsXml.getText(R.string.settings_about_data_shell) in healthPage)
    }

    @Test fun `known limits say what can still happen, not how a protection works`() {
        assertEquals(
            "An agent may follow instructions it reads in a message, on a web page or on screen. Where Asking is off, it can act on them before you know.",
            StringsXml.getText(R.string.settings_limit_words),
        )
        assertEquals("Codes in unusual formats may not be hidden from agents.", StringsXml.getText(R.string.settings_limit_codes))
        assertEquals(
            "Agents that can reach it share the same files, so one agent can leave a file for another to read.",
            StringsXml.getText(R.string.settings_limit_storage),
        )
    }
}

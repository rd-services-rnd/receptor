package app.receptor.broker.ui.screens

import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import receptor.core.policy.AgentMode

class OwnerWordsTest {
    private fun text(id: Int, vararg args: Any) = StringsXml.getText(id).format(*args)

    private fun sourceOf(path: String) = BrokerSourceTree.get(path).readText()

    @Test fun `the any-app setting is worded the same way wherever it shows`() {
        val words = "any app you haven't hidden"
        assertEquals("Use any app you haven't hidden", text(R.string.custom_any_app))
        assertEquals("Let Claude work in any app you haven't hidden?", text(R.string.abilities_any_app_ask, "Claude"))
        assertTrue(words in text(R.string.mode_up_lead_any_app, "Claude"))
        assertTrue(words in AgentMode.TRUSTED.subtitle.lowercase())
    }

    @Test fun `both warnings about pressing anything name the same buttons`() {
        val buttons = "including Send, Pay or Delete."
        assertTrue(text(R.string.approval_work_in_app_press, "Chat").endsWith(buttons))
        assertTrue(buttons in text(R.string.settings_limit_taps))
    }

    @Test fun `the wake row's line says when it wakes the phone, in one sentence`() {
        assertEquals("Asks you when an agent needs the locked phone.", text(R.string.settings_wake_explained))
    }

    @Test fun `the move-up sheet's risk warning holds only the risk`() {
        assertEquals("Risk level goes to Raised", text(R.string.mode_up_risk_rises, "Raised"))
        val sheet = sourceOf("MoveUpSheet.kt")
        val warning = sheet.lines().single { "R.string.mode_up_risk_rises" in it }
        assertFalse("text =" in warning, warning)
        assertFalse("mode_up_install" in StringsXml.texts)
    }

    @Test fun `a request's fingerprint prompt has no subtitle`() {
        val prompt = sourceOf("ApprovalActivity.kt").lines().single { "FingerprintPrompt.build(" in it }
        assertTrue("r.title, null," in prompt, prompt)
        assertFalse("approval_confirm_fingerprint" in StringsXml.texts)
    }

    @Test fun `the mode page says in words that giving more needs the fingerprint, with no bare glyph on its rows`() {
        assertEquals("Giving Claude more needs your fingerprint.", text(R.string.mode_more_needs_fingerprint, "Claude"))
        assertFalse("Glyphs.fingerprint" in sourceOf("ModeRows.kt"))
        assertFalse("common_fingerprint_required" in StringsXml.texts)
    }

    @Test fun `the requests channel says asks, not approval`() {
        assertEquals("When an agent asks you", text(R.string.notify_channel_requests_description))
    }

    @Test fun `the risk level change reads the same on the mode sheet and the risky switch sheet`() {
        assertEquals("Risk level goes to Raised", text(R.string.mode_up_risk_rises, "Raised"))
        assertEquals(
            "Agents can type into password fields. Risk level goes to at least High.",
            text(R.string.abilities_risk_turn_on_line, text(R.string.risk_line_passwords), "High"),
        )
    }
}

package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SetupTextTest {
    @Test
    fun `the first screen links both documents before the owner continues`() {
        val agreement = StringsXml.getText(R.string.setup_consent_agreement)
        assertEquals(
            """By continuing you agree to the <a href="https://receptor.sh/terms">Terms</a> and <a href="https://receptor.sh/privacy">Privacy Policy</a>.""",
            agreement,
        )
    }

    @Test
    fun `a refused, declined or first question is said plainly`() {
        assertEquals("Step access is off", StringsXml.getText(R.string.setup_health_off))
        assertEquals("Screen time access is off", StringsXml.getText(R.string.setup_usage_off))
        assertEquals("That number didn't match", StringsXml.getText(R.string.connect_mismatch))
        assertEquals("Claude wasn't connected", StringsXml.getText(R.string.connect_not_connected).format("Claude"))
        assertEquals("Go back to Claude Code to finish", StringsXml.getText(R.string.connect_finish_elsewhere).format("Claude Code"))
        assertEquals("Claude can read without asking again.", StringsXml.getText(R.string.approval_reads_without_asking).format("Claude"))
        assertEquals("To stop sharing, tap Claude in Receptor.", StringsXml.getText(R.string.approval_stop_sharing).format("Claude"))
        assertEquals("Help me choose with my AI app", StringsXml.getText(R.string.setup_help_me_choose))
        assertEquals("Let my AI app help me choose instead", StringsXml.getText(R.string.setup_help_me_choose_instead))
        assertEquals("Was this phone linked to Claude before?", StringsXml.getText(R.string.agent_phones_used_before).format("Claude"))
        assertEquals("Claude is connected to another phone", StringsXml.getText(R.string.agent_phones_on_another).format("Claude"))
        assertEquals("If the chat is empty, just paste. Your question is copied.", StringsXml.getText(R.string.setup_ask_copied))
    }

    @Test
    fun `signing in and connecting without an account say who receives what, who decides and how to stop`() {
        assertEquals("Signing in shares no phone data with Claude. You choose what it can see or change.", StringsXml.getText(R.string.setup_sign_in_shares).format("Claude"))
        assertEquals("Requests and replies go through Receptor's servers.", StringsXml.getText(R.string.setup_sign_in_servers))
        assertEquals("Only what you allow goes to Claude.", StringsXml.getText(R.string.setup_sign_in_own_server).format("Claude"))
        assertEquals(
            "You choose what your AI app can see and use on this phone. It receives only what you allow. To stop access, tap Pause on Home.",
            StringsXml.getText(R.string.setup_consent_scope),
        )
    }

    @Test
    fun `each access page says what is read, and how to turn it on`() {
        assertEquals("Read only.", StringsXml.getText(R.string.setup_health_disclosure))
        assertEquals("We never sell health data or use it for ads.", StringsXml.getText(R.string.privacy_health_use))
        assertEquals("Unlock times, apps you open and time spent in each.", StringsXml.getText(R.string.setup_usage_disclosure))
        assertEquals("Turn on Usage access for Receptor.", StringsXml.getText(R.string.setup_usage_how))
        assertEquals("Next, you choose whether to share this with Claude.", StringsXml.getText(R.string.abilities_request_next_line).format("Claude"))
        assertEquals("In Health Connect, open App permissions → Receptor and turn on Steps.", StringsXml.getText(R.string.setup_health_off_how))
        assertEquals("Can read without asking again. Can't make changes.", StringsXml.getText(R.string.approval_read_only))
    }

    @Test
    fun `notifications are explained before Android asks, and the owner is told when to come back`() {
        assertEquals("Turn on notifications", StringsXml.getText(R.string.setup_notify_title))
        assertEquals("Receptor will tell you when Claude is connected and when it needs your OK.", StringsXml.getText(R.string.setup_notify_body).format("Claude"))
        assertEquals("Turn on", StringsXml.getText(R.string.setup_notify_turn_on))
        assertEquals("Claude is connected", StringsXml.getText(R.string.connect_is_connected).format("Claude"))
        assertEquals("Tap to ask your first question.", StringsXml.getText(R.string.notify_connected_text))
        assertEquals("Finish in your browser, then come back to Receptor.", StringsXml.getText(R.string.connect_finish_return_line))
        assertEquals("To disconnect, open Claude on Home.", StringsXml.getText(R.string.approval_disconnect_later).format("Claude"))
    }

    @Test
    fun `setup has no allowed sites step`() {
        listOf("setup_sites_lead", "sites_add_another", "sites_added_heading").forEach { assertTrue(it !in StringsXml.texts, it) }
    }

    @Test
    fun `setup resources use the wireframe copy and drop removed SetupAccess strings`() {
        val copy = mapOf(
            R.string.setup_connection_service to "Receptor Code",
            R.string.setup_share_screen to "Read the screen and use apps",
            R.string.setup_connected_example to "What notifications do I have?",
            R.string.setup_abilities_on to "%1\$d on",
            R.string.abilities_step_open_page to "Open %1\$s and tap %2\$s. If Android says \"Restricted setting\", tap OK.",
            R.string.abilities_restricted_setting to "If you trust Receptor, open App info, tap the three dots and choose Allow restricted settings.",
            R.string.abilities_step_go_back to "Go back to %1\$s and turn %2\$s on.",
        )
        copy.forEach { (id, text) -> assertEquals(text, StringsXml.getText(id), StringsXml.getNameOf(id)) }
        assertTrue("setup_access_title" !in StringsXml.texts)
        assertTrue("setup_access_line" !in StringsXml.texts)
        assertTrue("setup_restricted_help" !in StringsXml.texts)
        assertTrue("setup_welcome_intro" !in StringsXml.texts)
        assertTrue("setup_share_line" !in StringsXml.texts)
        assertTrue("abilities_files_access_intro" !in StringsXml.texts)
    }

    @Test
    fun `the new setup strings read in plain British English`() {
        assertEquals("Hide apps", StringsXml.getText(R.string.apps_hide_count_none))
        assertEquals("Hide 1 app", StringsXml.getText(R.string.apps_hide_count_one).format(1))
        assertEquals("Hide 2 apps", StringsXml.getText(R.string.apps_hide_count_other).format(2))
        assertEquals("Finish setting up", StringsXml.getText(R.string.home_setup_finish))
        assertEquals("Code can send data to allowed sites.", StringsXml.getText(R.string.sites_send_warning))
        assertEquals("Suggested sites", StringsXml.getText(R.string.sites_suggested))
        assertEquals("Allow sites", StringsXml.getText(R.string.sites_allow_count_none))
        assertEquals("Allow 1 site", StringsXml.getText(R.string.sites_allow_count_one).format(1))
        assertEquals("Allow 3 sites", StringsXml.getText(R.string.sites_allow_count_other).format(3))
        assertEquals("Allow 1 site?", StringsXml.getText(R.string.sites_allow_many_ask_one).format(1))
        assertEquals("Allow 3 sites?", StringsXml.getText(R.string.sites_allow_many_ask_other).format(3))
    }

    @Test
    fun `the suggested sites carry one name and one warning`() {
        val texts = StringsXml.texts.values
        listOf("starter site", "Ask me for every site", "what agents read to allowed sites").forEach { phrase ->
            assertTrue(texts.none { phrase.lowercase() in it.lowercase() }, phrase)
        }
        listOf("setup_sites_line", "setup_sites_ask_every", "sites_select_starter", "sites_starter_warning", "approval_sandbox_choose_starter_sites", "sites_add_warning")
            .forEach { assertTrue(it !in StringsXml.texts, it) }
        val warning = StringsXml.getText(R.string.sites_send_warning)
        assertTrue(StringsXml.getText(R.string.sandbox_allowed_sites_note).startsWith(warning))
    }
}

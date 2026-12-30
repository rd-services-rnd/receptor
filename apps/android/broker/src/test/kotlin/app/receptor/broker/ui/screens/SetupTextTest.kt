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
        assertEquals("The numbers didn't match", StringsXml.getText(R.string.connect_mismatch))
        assertEquals("You're still signed out. Your question is saved.", StringsXml.getText(R.string.setup_still_signed_out))
        assertEquals("Claude wasn't connected", StringsXml.getText(R.string.connect_not_connected).format("Claude"))
        assertEquals("Nothing was shared.", StringsXml.getText(R.string.connect_nothing_shared))
        assertEquals("The connection timed out.", StringsXml.getText(R.string.connect_not_collected_line))
        assertEquals("Claude can read this without asking again.", StringsXml.getText(R.string.approval_reads_without_asking).format("Claude"))
        assertEquals("To stop sharing, tap Claude in Receptor.", StringsXml.getText(R.string.approval_stop_sharing).format("Claude"))
        assertEquals("Help me choose with my AI app", StringsXml.getText(R.string.setup_help_me_choose))
        assertEquals("If the chat is blank, paste the copied message and send it.", StringsXml.getText(R.string.setup_ask_copied))
    }

    @Test
    fun `signing in and connecting without an account say who receives what, who decides and how to stop`() {
        assertEquals("Signing in shares no phone data with Claude. You choose what it can see and use on this phone.", StringsXml.getText(R.string.setup_sign_in_shares).format("Claude"))
        assertEquals("Only what you allow goes to Claude through Receptor's servers.", StringsXml.getText(R.string.setup_sign_in_servers).format("Claude"))
        assertEquals("Only what you allow goes to Claude.", StringsXml.getText(R.string.setup_sign_in_own_server).format("Claude"))
        assertEquals(
            "You choose what your AI app can see and use on this phone. It receives only what you allow. To stop access, tap Pause on Home.",
            StringsXml.getText(R.string.setup_consent_scope),
        )
    }

    @Test
    fun `each access page says what is read, how to turn it on and that sharing is decided separately`() {
        assertEquals("Read only. You choose later whether to share them with Claude.", StringsXml.getText(R.string.setup_health_disclosure).format("Claude"))
        assertEquals("We never sell health data or use it for ads.", StringsXml.getText(R.string.privacy_health_use))
        assertEquals("Unlock times, apps you open and time spent in each.", StringsXml.getText(R.string.setup_usage_disclosure))
        assertEquals("Turn on usage access for Receptor, then come back.", StringsXml.getText(R.string.setup_usage_how))
        assertEquals("You decide separately what Claude can see.", StringsXml.getText(R.string.abilities_request_separately).format("Claude"))
        assertEquals("Next, you choose whether to share this with Claude.", StringsXml.getText(R.string.abilities_request_next_line).format("Claude"))
        assertEquals("In Health Connect, open App permissions → Receptor and turn on Steps.", StringsXml.getText(R.string.setup_health_off_how))
        assertEquals("Can read without asking again. Can't make changes.", StringsXml.getText(R.string.approval_read_only))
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
            R.string.abilities_restricted_setting to "If you trust Receptor, open App info, tap ⋮ and choose Allow restricted settings.",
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

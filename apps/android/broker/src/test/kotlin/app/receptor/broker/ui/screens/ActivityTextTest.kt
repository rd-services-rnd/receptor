package app.receptor.broker.ui.screens

import app.receptor.broker.BrokerSourceTree
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.auth.Connection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import app.receptor.broker.ui.toCountedStringId
import app.receptor.broker.ui.screens.activity.buildWhoSheetOptions
import app.receptor.broker.ui.screens.activity.resolveWhoChipText

class ActivityTextTest {
    private fun connection(id: String, name: String) =
        Connection(id, "rc_$id", name, "https://example.com/cb", "grant_$id", 1_000L, 1_000L, name = name)

    @Test
    fun `the empty feed says there is no activity yet, on Activity and on Home`() {
        assertEquals("No activity yet.", StringsXml.getText(R.string.activity_empty))
        assertEquals(false, "home_activity_empty" in StringsXml.texts)
    }

    @Test
    fun `a clean log check says no changes were found, with the entry count and the date it began`() {
        assertEquals("No changes found: 1,204 entries.", StringsXml.getText(R.string.activity_log_whole).format("1,204"))
        assertEquals(
            "No changes found: 1,204 entries since 3 Nov.",
            StringsXml.getText(R.string.activity_log_whole_since).format("1,204", "3 Nov"),
        )
    }

    @Test
    fun `the check and its warnings name Activity, not a log`() {
        assertEquals("Check Activity", StringsXml.getText(R.string.activity_check_log_now))
        assertEquals("Checking Activity…", StringsXml.getText(R.string.activity_checking_log))
        assertEquals("Entry 1,204 in Activity", StringsXml.getText(R.string.activity_entry_in_log).format("1,204"))
        assertEquals(
            "Activity was changed at entry 1,204. Entries after it can't be trusted.",
            StringsXml.getText(R.string.activity_log_altered_at).format("1,204"),
        )
        assertEquals("Activity was changed. Entries after the change can't be trusted.", StringsXml.getText(R.string.activity_log_altered))
    }

    @Test
    fun `a refused agent reads as a refused request, not a call`() {
        assertEquals("Refused a request from Claude", StringsXml.getText(R.string.feed_token_refused_from).format("Claude"))
        assertEquals("Refused a request from an unknown agent", StringsXml.getText(R.string.feed_token_refused_unknown))
    }

    @Test
    fun `several steps read as steps, and background work as a program`() {
        assertEquals("Ran 31 steps in Clock", StringsXml.getText(R.string.feed_ran_job_in_app).format("31", "Clock"))
        assertEquals("Ran 5 steps using screen and location", StringsXml.getText(R.string.feed_ran_job_kinds).format("5", "screen and location"))
        assertEquals("Ran 4 steps", StringsXml.getText(R.string.feed_ran_job).format("4"))
        assertEquals("Started a background program", StringsXml.getText(R.string.feed_started_job))
        assertEquals("Checked background programs", StringsXml.getText(R.string.feed_read_job))
    }

    @Test
    fun `the feed says how many shell commands in a group failed and that it is still loading`() {
        assertEquals("2 failed", StringsXml.getText(R.string.activity_shell_failed_count).format("2"))
        assertEquals("Failed", StringsXml.getText(R.string.activity_entry_failed))
        assertEquals("Loading activity…", StringsXml.getText(R.string.activity_loading))
    }

    @Test
    fun `a command Activity has no words for never shows its name or exit code`() {
        assertEquals("Ran a command", StringsXml.getText(R.string.feed_ran))
        assertEquals("Couldn't run a command", StringsXml.getText(R.string.feed_couldnt).format(StringsXml.getText(R.string.feed_run_command)))
        assertEquals("It failed", StringsXml.getText(R.string.feed_it_failed))
        assertEquals("run a command", app.receptor.broker.commands.verbFor("frobnicate now", null))
    }

    @Test
    fun `a contact or event change stopped before it was read still says what it was`() {
        val verbs = listOf("contacts add", "contacts edit", "contacts delete", "calendar add", "calendar edit", "calendar delete", "call state")
            .map { app.receptor.broker.commands.verbFor(it, null) }

        assertEquals(listOf("add a contact", "edit a contact", "delete a contact", "add an event", "edit an event", "delete an event", "check for a call"), verbs)
    }

    @Test
    fun `a photo command stopped before it was read still says what it was`() {
        val verbs = listOf("photos search", "photos sheet", "photos subjects", "photos get", "photos save")
            .map { app.receptor.broker.commands.verbFor(it, null) }

        assertEquals(listOf("search photos", "make a photo contact sheet", "check photo subjects", "read a photo", "save to Photos"), verbs)
    }

    @Test
    fun `code an agent ran reads as code, alone or in a group`() {
        assertEquals("Ran code", StringsXml.getText(R.string.feed_ran_shell_command))
        assertEquals("Ran code 3 times", StringsXml.getText(R.string.activity_ran_shell_commands).format("3"))
    }

    @Test
    fun `a removed connection keeps A removed connection on the Who chip and in the sheet`() {
        val active = listOf(connection("c1", "Claude"))
        assertEquals("Who", resolveWhoChipText(null, active, StringsXml::getText))
        assertEquals("Claude", resolveWhoChipText("c1", active, StringsXml::getText))
        assertEquals("A removed connection", resolveWhoChipText("c2", active, StringsXml::getText))
        assertEquals(
            listOf(
                null to "Everyone",
                "c1" to "Claude",
                "c2" to "A removed connection",
                "owner" to "You",
                "system" to "Receptor",
            ),
            buildWhoSheetOptions("c2", active, StringsXml::getText),
        )
    }

    @Test
    fun `the copy button says commands when an entry holds more than one`() {
        fun label(count: Int) = StringsXml.getText(toCountedStringId(R.string.activity_copy_command, R.string.activity_copy_commands, count))
        assertEquals("Copy command", label(1))
        assertEquals("Copy commands", label(2))
        val parts = BrokerSourceTree.get("FeedParts.kt").readText()
        assertTrue("countedStringResource(R.string.activity_copy_command, R.string.activity_copy_commands, commands.size)" in parts)
    }
}

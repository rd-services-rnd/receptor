package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.policy.AgentRemoval
import receptor.core.policy.AgentRemoval.StoppedJobs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import app.receptor.broker.ui.screens.agent.DisconnectWho
import app.receptor.broker.ui.screens.agent.buildDisconnectLead
import app.receptor.broker.ui.screens.agent.buildDisconnectTitle
import app.receptor.broker.ui.screens.agent.listDisconnectFacts

class DisconnectSheetTextTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private fun facts(removal: AgentRemoval) = listDisconnectFacts(removal, { "${it / 1_000_000} MB" }, ::text)

    private val programs = StringsXml.getText(R.string.sandbox_row_running_jobs)

    @Test fun theTitleNamesOneAgentOrCountsSeveral() {
        assertEquals("Disconnect Claude?", buildDisconnectTitle(DisconnectWho.One("Claude"), ::text))
        assertEquals("Disconnect both connections?", buildDisconnectTitle(DisconnectWho.Many(2), ::text))
        assertEquals("Disconnect all 3 connections?", buildDisconnectTitle(DisconnectWho.Many(3), ::text))
    }

    @Test fun theLeadSaysEachAgentMustSignInAgain() {
        assertEquals("It will have to sign in again.", buildDisconnectLead(DisconnectWho.One("Claude"), ::text))
        assertEquals("Each will have to sign in again.", buildDisconnectLead(DisconnectWho.Many(3), ::text))
    }

    @Test fun theFactsSayWhatDisconnectingWillDeleteOrStop() {
        val removal = AgentRemoval(AgentRemoval.Sandbox.Measured(14_000_000), deletedTriggers = 1, stoppedJobs = StoppedJobs.Counted(2))
        assertEquals(
            listOf("Sandbox" to "Uninstall in App info to delete 14 MB", "Triggers" to "1 will be deleted", programs to "2 will stop"),
            facts(removal),
        )
        assertEquals(
            listOf("Sandbox" to "Uninstall in App info to delete its files", programs to "Will stop"),
            facts(AgentRemoval(AgentRemoval.Sandbox.Unmeasured, deletedTriggers = null, stoppedJobs = StoppedJobs.Uncounted)),
        )
        assertEquals(emptyList(), facts(AgentRemoval(null, null, null)))
    }

    @Test fun triggerCountsMoveFromTheLeadToTheFacts() {
        listOf("one", "many").flatMap { n -> listOf("one", "other").map { "home_disconnect_${n}_line_with_triggers_$it" } }
            .forEach { assertFalse(it in StringsXml.texts, it) }
    }
}

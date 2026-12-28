package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import receptor.core.auth.Connection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import app.receptor.broker.ui.screens.home.PauseChoices
import app.receptor.broker.ui.screens.home.PauseTarget

class PauseChoicesTest {
    private val getText: (Int, List<Any>) -> String = { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }
    private val claude = Connection("a", "client", "Claude", "https://example.com/", "grant", 1, 1)
    private val gemini = Connection("b", "client", "Gemini", "https://example.com/", "grant", 1, 1)

    @Test fun anAgentCanBeChosenOnlyWhileItIsConnectedAndNotPaused() {
        assertEquals(gemini, PauseChoices.findAgent(PauseTarget.Agent("b"), listOf(claude, gemini), pausedIds = setOf("a")))
        assertNull(PauseChoices.findAgent(PauseTarget.Agent("a"), listOf(claude, gemini), pausedIds = setOf("a")))
        assertNull(PauseChoices.findAgent(PauseTarget.Agent("gone"), listOf(claude, gemini), pausedIds = emptySet()))
    }

    @Test fun aChosenAgentThatDisconnectsOrPausesFallsBackToEverything() {
        val agents = listOf(claude, gemini)
        assertEquals(PauseTarget.Agent("b"), PauseChoices.resolve(PauseTarget.Agent("b"), agents, pausedIds = emptySet()))
        assertEquals(PauseTarget.Everything, PauseChoices.resolve(PauseTarget.Agent("b"), agents, pausedIds = setOf("b")))
        assertEquals(PauseTarget.Everything, PauseChoices.resolve(PauseTarget.Agent("b"), listOf(claude), pausedIds = emptySet()))
        assertEquals(PauseTarget.Everything, PauseChoices.resolve(PauseTarget.Everything, agents, pausedIds = emptySet()))
    }

    @Test fun theTotalShowsOnlyWhenEveryCountIsKnownAndSomethingRuns() {
        assertEquals(3, PauseChoices.findShownTotalJobs(listOf(1, 2)))
        assertNull(PauseChoices.findShownTotalJobs(listOf(0, 0)))
        assertNull(PauseChoices.findShownTotalJobs(listOf(2, null)))
        assertNull(PauseChoices.findShownTotalJobs(emptyList()))
    }

    @Test fun anAgentRowHidesAZeroOrUnknownCount() {
        assertEquals(2, PauseChoices.findShownJobs(2))
        assertNull(PauseChoices.findShownJobs(0))
        assertNull(PauseChoices.findShownJobs(null))
    }

    @Test fun theEverythingRowCountsAgentsInPlainWords() {
        assertEquals("All 3 agents", PauseChoices.buildEverythingLine(3, getText))
        assertEquals("1 agent", PauseChoices.buildEverythingLine(1, getText))
        assertNull(PauseChoices.buildEverythingLine(0, getText))
    }

    @Test fun aRowJoinsItsLineAndItsRunningPrograms() {
        assertEquals("All 3 agents · 2 running programs", PauseChoices.buildRowLine("All 3 agents", 2, getText))
        assertEquals("Trusted · 1 running program", PauseChoices.buildRowLine("Trusted", 1, getText))
        assertEquals("Trusted", PauseChoices.buildRowLine("Trusted", null, getText))
        assertEquals("4 running programs", PauseChoices.buildRowLine(null, 4, getText))
        assertNull(PauseChoices.buildRowLine(null, null, getText))
    }
}

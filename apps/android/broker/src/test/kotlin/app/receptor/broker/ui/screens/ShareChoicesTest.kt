package app.receptor.broker.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals

class ShareChoicesTest {
    private val stored = mutableMapOf("a" to true, "b" to false)

    private fun choicesFor(agentIds: List<String>, ownerChoices: Map<String, Boolean> = emptyMap()) =
        buildShareChoices(agentIds, ownerChoices) { stored.getValue(it) }

    @Test fun everyAgentStartsAsTheOwnerLeftIt() {
        assertEquals(mapOf("a" to true, "b" to false), choicesFor(listOf("a", "b")))
    }

    @Test fun theOwnersChoiceInTheSheetWins() {
        assertEquals(mapOf("a" to false, "b" to true), choicesFor(listOf("a", "b"), mapOf("a" to false, "b" to true)))
    }

    @Test fun anAgentThatConnectsWhileTheSheetIsOpenStartsAsStored() {
        val ownerChoices = mapOf("a" to false)
        stored["late"] = false

        assertEquals(mapOf("a" to false, "b" to false, "late" to false), choicesFor(listOf("a", "b", "late"), ownerChoices))
    }

    @Test fun theAgentTheSheetWasOpenedForStartsOnAndTheOthersStartAsStored() {
        stored["c"] = false

        assertEquals(mapOf("a" to true, "b" to true, "c" to false), choicesFor(listOf("a", "b", "c"), buildStartingChoices("b")))
    }

    @Test fun theOwnerCanSwitchTheAgentTheSheetWasOpenedForOffAgain() {
        assertEquals(mapOf("a" to true, "b" to false), choicesFor(listOf("a", "b"), buildStartingChoices("b") + ("b" to false)))
    }

    @Test fun aSheetOpenedForNoAgentStartsWithNoChoiceMade() {
        assertEquals(emptyMap(), buildStartingChoices(null))
    }

    @Test fun anAgentRemovedWhileItsSheetIsOpenIsLeftOut() {
        assertEquals(mapOf("a" to true), choicesFor(listOf("a"), buildStartingChoices("b")))
    }

    @Test fun aChoiceForAnAgentThatIsNoLongerListedIsLeftOut() {
        assertEquals(mapOf("a" to true), choicesFor(listOf("a"), mapOf("gone" to false)))
    }
}

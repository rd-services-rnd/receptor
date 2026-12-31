package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.home.buildUnfinishedSetupCard
import app.receptor.broker.ui.screens.home.canAskNow
import receptor.core.abilities.AbilityId
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.setup.UnfinishedSetup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnfinishedSetupCardTest {
    private val taps = mutableListOf<String>()

    private val connection = Connection("a", "", "Claude", "", "", 1, 1)

    private fun build(unfinished: UnfinishedSetup, isOnComputer: Boolean = false) = buildUnfinishedSetupCard(
        unfinished, isOnComputer, connect = { taps += "connect" }, tryAgain = { taps += "try again" }, openBrowser = { taps += "open browser" },
    ) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    private fun tapOnly(unfinished: UnfinishedSetup): String {
        val card = checkNotNull(build(unfinished))
        assertNull(card.text)
        card.actions.single().onClick()
        return "${card.title} / ${card.actions.single().text}"
    }

    @Test fun `each unfinished step has a title and one way on, and says nothing about the saved question`() {
        assertEquals("Finish connecting Claude / Continue", tapOnly(UnfinishedSetup.Connect(ConnectClient.CLAUDE)))
        assertEquals("Finish setting up / Continue", tapOnly(UnfinishedSetup.Connect(null)))
        assertEquals("Finish connecting Claude / Open browser", tapOnly(UnfinishedSetup.Finish(connection)))
        assertEquals("Claude didn't finish connecting / Try again", tapOnly(UnfinishedSetup.TryAgain(connection)))
        assertEquals("Finish connecting your AI app / Continue", tapOnly(UnfinishedSetup.Connect(ConnectClient.OTHER)))
        assertEquals(listOf("connect", "connect", "open browser", "try again", "connect"), taps)
    }

    @Test fun `a sign-in under way on a computer is finished there, not in this phone's browser`() {
        val card = checkNotNull(build(UnfinishedSetup.Finish(connection), isOnComputer = true))
        assertEquals("Finish connecting Claude on your computer", card.title)
        assertNull(card.text)
        assertEquals(emptyList(), card.actions)
    }

    @Test fun `a saved question is not one of the things that need the owner`() {
        FirstQuestion.entries.forEach { assertNull(build(UnfinishedSetup.Ask(it, connection))) }
    }

    @Test fun `a saved question is offered only once the agent has what it needs`() {
        assertTrue(canAskNow(FirstQuestion.RECENT_STEPS, setOf(AbilityId.HEALTH), hasOffer = true))
        assertFalse(canAskNow(FirstQuestion.RECENT_STEPS, emptySet(), hasOffer = true))
        assertFalse(canAskNow(FirstQuestion.RECENT_STEPS, setOf(AbilityId.HEALTH), hasOffer = false))
        assertTrue(canAskNow(FirstQuestion.HELP_ME_CHOOSE, emptySet(), hasOffer = false))
    }
}

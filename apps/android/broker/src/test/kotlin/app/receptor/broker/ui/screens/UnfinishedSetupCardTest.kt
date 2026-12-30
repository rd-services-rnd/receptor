package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.home.buildUnfinishedSetupCard
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.setup.UnfinishedSetup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UnfinishedSetupCardTest {
    private val taps = mutableListOf<String>()

    private fun build(unfinished: UnfinishedSetup, hasQuestion: Boolean = true) = buildUnfinishedSetupCard(
        unfinished, hasQuestion, connect = { taps += "connect" }, tryAgain = { taps += "try again" }, ask = { taps += "ask" }, dismiss = { taps += "dismiss" },
    ) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    private fun ask(question: FirstQuestion, name: String) = build(UnfinishedSetup.Ask(question, Connection("a", "", name, "", "", 1, 1)))

    @Test fun `someone still connecting is led back to their app and told the question is kept`() {
        val card = build(UnfinishedSetup.Connect(ConnectClient.CLAUDE))
        assertEquals("Finish connecting Claude", card.title)
        assertEquals("Your question is saved.", card.text)
        assertEquals(listOf("Continue"), card.actions.map { it.text })
        card.actions.single().onClick()
        assertEquals(listOf("connect"), taps)
    }

    @Test fun `an app that never finished is tried again, and one that still can is only pointed at`() {
        val connection = Connection("a", "", "Claude", "", "", 1, 1)
        val finish = build(UnfinishedSetup.Finish(connection))
        assertEquals("Go back to Claude to finish connecting", finish.title)
        assertEquals(emptyList(), finish.actions)
        val again = build(UnfinishedSetup.TryAgain(connection))
        assertEquals("Claude didn't finish connecting", again.title)
        again.actions.single().onClick()
        assertEquals(listOf("try again"), taps)
    }

    @Test fun `without a chosen app or question the card still leads to connecting`() {
        assertEquals("Finish connecting your AI app", build(UnfinishedSetup.Connect(null)).title)
        assertNull(build(UnfinishedSetup.Connect(ConnectClient.CHATGPT), hasQuestion = false).text)
    }

    @Test fun `each question waits under its own name until it is asked or put away`() {
        assertEquals(
            listOf("Your photo question is ready", "Your steps question is ready", "Your screen time question is ready", "Your first question is ready"),
            FirstQuestion.entries.map { ask(it, "Claude").title },
        )
        val card = ask(FirstQuestion.RECENT_PETS, "Claude")
        assertEquals(listOf("Ask in Claude", "Dismiss"), card.actions.map { it.text })
        card.actions.forEach { it.onClick() }
        assertEquals(listOf("ask", "dismiss"), taps)
        assertEquals("Copy question", ask(FirstQuestion.RECENT_PETS, "MCP Inspector").actions.first().text)
    }
}

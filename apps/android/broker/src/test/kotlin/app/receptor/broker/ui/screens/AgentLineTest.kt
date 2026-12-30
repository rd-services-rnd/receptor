package app.receptor.broker.ui.screens

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.date
import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.ui.screens.agent.toAgentLine

class AgentLineTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private val unused = Connection("c1", "rc_c1", "Claude", "https://claude.ai/callback", "grant_c1", 1_000L, 1_000L)
    private val connected = date(unused.createdAt)

    @Test fun `a paused agent's page says it is paused in its header line`() {
        assertEquals("claude.ai · connected $connected · paused", toAgentLine(unused, isSignedIn = true, isPaused = true, ::text))
    }

    @Test fun `signed out comes before paused, and an agent that is neither shows its use`() {
        assertEquals("claude.ai · connected $connected · signed out", toAgentLine(unused, isSignedIn = false, isPaused = true, ::text))
        assertEquals("claude.ai · connected $connected · not used yet", toAgentLine(unused, isSignedIn = true, isPaused = false, ::text))
    }

    @Test fun `an agent that hasn't collected its sign-in is approved, not connected`() {
        val approved = unused.copy(path = SignInPath.ReceptorAddress)
        assertEquals("claude.ai · approved $connected · not used yet", toAgentLine(approved, isSignedIn = true, isPaused = false, ::text))
        assertEquals("claude.ai · connected $connected · not used yet", toAgentLine(approved.copy(collectedAt = 2_000L), isSignedIn = true, isPaused = false, ::text))
    }
}

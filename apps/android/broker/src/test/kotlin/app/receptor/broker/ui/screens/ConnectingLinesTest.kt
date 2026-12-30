package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.ui.screens.agent.listConnectingLines
import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.connect.SignInCollection
import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectingLinesTest {
    private val hosted = Connection("a", "", "Claude", "", "", 1, 1, path = SignInPath.ReceptorAddress)

    private fun listLines(connection: Connection, nowMs: Long) = listConnectingLines(listOf(connection), emptySet(), nowMs)

    @Test fun `an agent that has not collected its sign-in is connecting, then not connected`() {
        assertEquals(mapOf("a" to R.string.home_agent_connecting), listLines(hosted, nowMs = 2))
        assertEquals(mapOf("a" to R.string.home_agent_not_connected), listLines(hosted, nowMs = 1 + SignInCollection.LIMIT_MS))
    }

    @Test fun `an agent that has connected before keeps its ordinary line`() {
        assertEquals(emptyMap(), listLines(hosted.copy(lastUsedAt = 5), nowMs = 6))
        assertEquals(emptyMap(), listConnectingLines(listOf(hosted), ready = null, nowMs = 2))
    }
}

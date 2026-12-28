package receptor.core.connection

import receptor.core.auth.Connection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeLineTest {
    private fun connection(id: String, lastUsedAt: Long = 10) = Connection(id, "", id, "", "", 10, lastUsedAt)

    @Test fun `an empty home has no agent summary`() {
        assertEquals(HomeLine.Empty, HomeLine.build(emptyList(), setOf("gone"), emptySet()))
    }

    @Test fun `creation does not count as use`() {
        assertNull(connection("a").findLastUsedAt())
        assertEquals(HomeLine.Unused(2), HomeLine.build(listOf(connection("a"), connection("b", 9)), emptySet(), emptySet()))
    }

    @Test fun `the most recently used agent supplies the time`() {
        assertEquals(HomeLine.Used(3, 30),
            HomeLine.build(listOf(connection("a", 30), connection("b", 20), connection("c")), setOf("gone"), emptySet()))
    }

    @Test fun `the paused count takes precedence and ignores disconnected agents`() {
        val connections = listOf(connection("a", 30), connection("b"))
        assertEquals(HomeLine.PausedAgents(1, 1), HomeLine.build(connections, setOf("a", "gone"), emptySet()))
        assertEquals(HomeLine.PausedAgents(0, 2), HomeLine.build(connections, setOf("a", "b"), emptySet()))
    }

    @Test fun `signed-out agents are counted apart from active ones, and disconnected agents are ignored`() {
        val connections = listOf(connection("a", 30), connection("b"), connection("c"))
        assertEquals(HomeLine.SignedOut(2, 1), HomeLine.build(connections, emptySet(), setOf("a", "gone")))
        assertEquals(HomeLine.SignedOut(1, 2), HomeLine.build(connections, emptySet(), setOf("b", "c")))
    }

    @Test fun `a paused agent is not counted as active when another agent is signed out`() {
        val connections = listOf(connection("a", 30), connection("b"), connection("c"))
        assertEquals(HomeLine.PausedAndSignedOut(1, 1, 1), HomeLine.build(connections, setOf("b"), setOf("a", "gone")))
    }

    @Test fun `an agent both paused and signed out counts once, as signed out`() {
        val connections = listOf(connection("a", 30), connection("b"), connection("c"))
        assertEquals(HomeLine.PausedAndSignedOut(1, 1, 1), HomeLine.build(connections, setOf("a", "b"), setOf("a")))
        assertEquals(HomeLine.SignedOut(2, 1), HomeLine.build(connections, setOf("a"), setOf("a")))
    }
}

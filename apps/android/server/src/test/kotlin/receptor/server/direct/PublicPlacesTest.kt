package receptor.server.direct

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PublicPlacesTest {
    private val closed = mutableListOf<String>()

    private fun PublicPlaces.enter(name: String) = enter { closed += name }

    @Test fun `the oldest stranger still sending gives way`() = runTest {
        val places = PublicPlaces(maxStrangers = 3, maxAgents = 1)
        val holders = listOf("answered", "older", "newer").map { assertNotNull(places.enter(it)) }
        val sending = holders.drop(1).map { launch(start = CoroutineStart.UNDISPATCHED) { it.receive { awaitCancellation() } } }
        assertNotNull(places.enter("next"))
        assertEquals(listOf("older"), closed)
        sending.forEach { it.cancel() }
    }

    @Test fun `a request being answered is never cut off`() {
        val places = PublicPlaces(maxStrangers = 1, maxAgents = 1)
        val answered = assertNotNull(places.enter("answered"))
        assertNull(places.enter("next"))
        answered.leave()
        assertNotNull(places.enter("later"))
        assertEquals(emptyList(), closed)
    }

    @Test fun `a connection that ended before its request was read gives way`() = runTest {
        val endings = mapOf<String, suspend () -> String?>("hung up" to { error("Connection closed") }, "timed out" to { null })
        for ((name, read) in endings) {
            val places = PublicPlaces(maxStrangers = 1, maxAgents = 1)
            val ended = assertNotNull(places.enter(name))
            runCatching { ended.receive(read) }
            assertNotNull(places.enter("next"), name)
        }
        assertEquals(endings.keys.toList(), closed)
    }

    @Test fun `a request that was read is not cut off while it is answered`() = runTest {
        val places = PublicPlaces(maxStrangers = 1, maxAgents = 1)
        assertNotNull(places.enter("answering")).receive { "request" }
        assertNull(places.enter("next"))
        assertEquals(emptyList(), closed)
    }

    @Test fun `an agent whose read failed keeps its place`() = runTest {
        val places = PublicPlaces(maxStrangers = 1, maxAgents = 0)
        val agent = assertNotNull(places.enter("agent"))
        agent.moveToAgents()
        assertFailsWith<IllegalStateException> { agent.receive { error("Connection closed") } }
        assertNull(places.enter("next"))
        assertEquals(emptyList(), closed)
    }

    @Test fun `agents over their own places keep the one they came in on`() = runTest {
        val places = PublicPlaces(maxStrangers = 1, maxAgents = 1)
        assertNotNull(places.enter("first")).moveToAgents()
        val second = assertNotNull(places.enter("second"))
        second.moveToAgents()
        val sending = launch(start = CoroutineStart.UNDISPATCHED) { second.receive { awaitCancellation() } }
        assertNull(places.enter("stranger"))
        assertEquals(emptyList(), closed)
        sending.cancel()
    }
}

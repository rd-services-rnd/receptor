package receptor.core.policy

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.approval.AskLimit
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class PolicyAskLimitTest {
    private val clock = Clock { 1_000L }
    private val settings = object : Settings {
        override fun isAgentPaused(connectionId: String) = false
        override fun findAgent(connectionId: String): AgentSettings? = null
        override fun ability(call: Call): CommandFailure? = null
    }
    private val policy = Policy({ error("unused") }, Sessions(clock), settings, clock)

    private suspend fun ask(connectionId: String = "c1", answer: suspend () -> Answer) = policy.askWithinLimit(connectionId, Answer::isMiss, answer)

    @Test fun anAgentHasAFewRequestsOpenAtOnceAndOtherAgentsAreUnaffected() = runTest {
        val answer = CompletableDeferred<Answer>()
        val open = List(AskLimit.MAX_OPEN_REQUESTS) { async { ask { answer.await() } } }
        runCurrent()
        assertEquals("busy", assertFailsWith<CommandFailure> { ask { Answer.APPROVED } }.reason)
        assertEquals(Answer.APPROVED, ask("c2") { Answer.APPROVED })
        answer.complete(Answer.APPROVED)
        assertEquals(List(AskLimit.MAX_OPEN_REQUESTS) { Answer.APPROVED }, open.awaitAll())
        assertEquals(Answer.APPROVED, ask { Answer.APPROVED })
    }

    @Test fun aRequestCancelledWhileItWaitsCountsAsAMiss() = runTest {
        repeat(AskLimit.MISSES_BEFORE_PAUSE) {
            val waiting = launch { ask { CompletableDeferred<Answer>().await() } }
            runCurrent()
            waiting.cancelAndJoin()
        }
        assertEquals("asking-paused", assertFailsWith<CommandFailure> { ask { Answer.APPROVED } }.reason)
    }

    @Test fun pausingReceptorIsNotAMiss() = runTest {
        repeat(AskLimit.MISSES_BEFORE_PAUSE) { ask { Answer.PAUSED } }
        assertEquals(Answer.APPROVED, ask { Answer.APPROVED })
    }
}

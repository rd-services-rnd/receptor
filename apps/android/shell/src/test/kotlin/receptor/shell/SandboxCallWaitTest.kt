package receptor.shell

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SandboxCallWaitTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val frozen = CountDownLatch(1)

    @AfterTest fun thawAndCancel() {
        frozen.countDown()
        scope.cancel()
    }

    @Test fun theTimeLimitIsTenSeconds() {
        assertEquals(10_000L, SandboxCallWait.TIME_LIMIT_MS)
    }

    @Test fun aCallThatNeverReturnsEndsAsNoAnswerWithinTheLimit() = runBlocking {
        val startedMs = System.currentTimeMillis()
        val outcome = SandboxCallWait.await(scope, timeLimitMs = 200) { withContext(NonCancellable) { frozen.await() }; true }
        assertEquals(SandboxCallWait.Outcome.NoAnswer, outcome)
        assertTrue(System.currentTimeMillis() - startedMs < 5_000)
    }

    @Test fun aCallThatAnswersInTimeKeepsItsAnswer() = runBlocking {
        assertEquals(SandboxCallWait.Outcome.Answered(true), SandboxCallWait.await(scope, timeLimitMs = 5_000) { true })
        assertEquals(SandboxCallWait.Outcome.Answered(null), SandboxCallWait.await(scope, timeLimitMs = 5_000) { null })
    }

    @Test fun aCallLeftWithoutAnAnswerStillFinishesWhenTheSandboxReturns() = runBlocking {
        val finished = CompletableDeferred<Unit>()
        val outcome = SandboxCallWait.await(scope, timeLimitMs = 100) {
            withContext(NonCancellable) { frozen.await() }
            finished.complete(Unit)
            true
        }
        assertEquals(SandboxCallWait.Outcome.NoAnswer, outcome)
        frozen.countDown()
        finished.await()
    }
}

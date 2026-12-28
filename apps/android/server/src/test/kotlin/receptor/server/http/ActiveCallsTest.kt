package receptor.server.http

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveCallsTest {
    @Test fun `calls that outlast the grace are cut off and shorter ones finish`() = runTest {
        val calls = ActiveCalls()
        var hasFinished = false
        val short = launch { calls.track { delay(100); hasFinished = true } }
        val long = launch { calls.track<Unit> { awaitCancellation() } }
        runCurrent()
        calls.end(graceMs = 500)
        short.join()
        long.join()
        assertTrue(hasFinished)
        assertTrue(long.isCancelled)
        assertFalse(short.isCancelled)
    }
}

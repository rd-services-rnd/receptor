package app.receptor.module.sms

import android.app.Activity
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SentResultsTest {
    private val failure = 1

    @Test fun `a single part is sent when its result is OK`() {
        val results = SentResults(1)
        results.record(0, Activity.RESULT_OK)
        assertEquals(SentResults.Outcome.SENT, results.await(0))
    }

    @Test fun `every part must be OK before the text is sent`() {
        val results = SentResults(3)
        results.record(0, Activity.RESULT_OK)
        results.record(2, Activity.RESULT_OK)
        assertEquals(SentResults.Outcome.TIMED_OUT, results.await(20))
        results.record(1, Activity.RESULT_OK)
        assertEquals(SentResults.Outcome.SENT, results.await(0))
    }

    @Test fun `the same part reported twice is not two parts`() {
        val results = SentResults(2)
        results.record(0, Activity.RESULT_OK)
        results.record(0, Activity.RESULT_OK)
        assertEquals(SentResults.Outcome.TIMED_OUT, results.await(20))
    }

    @Test fun `a failed part is a failure even after the others were sent`() {
        val results = SentResults(3)
        results.record(0, Activity.RESULT_OK)
        results.record(1, failure)
        results.record(2, Activity.RESULT_OK)
        assertEquals(SentResults.Outcome.FAILED, results.await(0))
    }

    @Test fun `a failure ends the wait at once`() {
        val results = SentResults(2)
        results.record(1, failure)
        val startedMs = System.nanoTime() / 1_000_000
        assertEquals(SentResults.Outcome.FAILED, results.await(10_000))
        assertTrue(System.nanoTime() / 1_000_000 - startedMs < 5_000)
    }

    @Test fun `no result by the deadline is a time out`() {
        assertEquals(SentResults.Outcome.TIMED_OUT, SentResults(1).await(20))
        assertEquals(SentResults.Outcome.TIMED_OUT, SentResults(1).await(0))
    }

    @Test fun `a result that arrives while waiting ends the wait`() {
        val results = SentResults(1)
        val sender = thread { Thread.sleep(50); results.record(0, Activity.RESULT_OK) }
        assertEquals(SentResults.Outcome.SENT, results.await(5_000))
        sender.join()
    }

    @Test fun `a result for a part the text does not have is ignored`() {
        val results = SentResults(1)
        results.record(-1, failure)
        results.record(1, failure)
        results.record(0, Activity.RESULT_OK)
        assertEquals(SentResults.Outcome.SENT, results.await(0))
    }
}

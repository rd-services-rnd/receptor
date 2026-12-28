package receptor.core

import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertFailsWith

class FailureRecorderTest {
    @Test fun recordsOneStableEventAndPreservesTheFailure() {
        for (failure in listOf(IllegalArgumentException("private test content"), AssertionError("private test content"), CancellationException("private test content"))) {
            val events = mutableListOf<String>()
            val recorder: FailureRecorder = events::add
            val result = recorder.catchAndRecordFailure("Operation failed") { throw failure }
            assertSame(failure, result.exceptionOrNull())
            assertEquals(listOf("Operation failed"), events)
        }
    }

    @Test fun preservesTheValueAndRecordsNothingOnSuccess() {
        val events = mutableListOf<String>()
        val recorder: FailureRecorder = events::add
        val value = Any()
        assertSame(value, recorder.catchAndRecordFailure("Operation failed") { value }.getOrThrow())
        assertEquals(emptyList(), events)
    }

    @Test fun deliberatelyDroppedFailureIsHandledByTheRecorderOnce() {
        val events = mutableListOf<String>()
        val recorder: FailureRecorder = events::add
        recorder.runOrLetRecorderHandleFailure("Cleanup failed") { error("private test content") }
        recorder.runOrLetRecorderHandleFailure("Cleanup failed") { }
        assertEquals(listOf("Cleanup failed"), events)
    }

    @Test fun expectedStateFailuresUseTheirRecorderOnceWithoutExceptionDetails() {
        val warnings = mutableListOf<String>()
        val expected = mutableListOf<String>()
        val recorder: FailureRecorder = warnings::add
        val failure = IllegalArgumentException("private test content")
        val result = recorder.catchAndRecordFailure("Expected state unavailable", expected::add, { it is IllegalArgumentException }) { throw failure }
        assertSame(failure, result.exceptionOrNull())
        assertEquals(emptyList(), warnings)
        assertEquals(listOf("Expected state unavailable"), expected)
    }

    @Test fun cancellationIsRethrownWithoutRecordingWhenTheCallerAsksForIt() {
        val events = mutableListOf<String>()
        val recorder: FailureRecorder = events::add
        val cancellation = CancellationException("private test content")
        val thrown = assertFailsWith<CancellationException> {
            recorder.catchAndRecordFailureRethrowingCancellation("Report failed") { throw cancellation }
        }
        assertSame(cancellation, thrown)
        assertEquals(emptyList(), events)
    }

    @Test fun otherFailuresAreRecordedOnceWhenCancellationIsRethrown() {
        val events = mutableListOf<String>()
        val recorder: FailureRecorder = events::add
        val failure = IllegalStateException("private test content")
        val result = recorder.catchAndRecordFailureRethrowingCancellation("Report failed") { throw failure }
        assertSame(failure, result.exceptionOrNull())
        assertEquals(listOf("Report failed"), events)
    }
}

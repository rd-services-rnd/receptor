package receptor.core.connect

import kotlin.test.Test
import kotlin.test.assertEquals

class WaitStateTest {
    private fun decide(
        isPaused: Boolean = false,
        isRunning: Boolean = true,
        isStartFailed: Boolean = false,
        isSilent: Boolean = false,
        waitedMs: Long = 0L,
    ) = WaitState.decide(isPaused, isRunning, isStartFailed, isSilent, waitedMs)

    @Test fun aRunningReceptorListensForSignIns() {
        assertEquals(WaitState.LISTENING, decide(waitedMs = 60_000L))
    }

    @Test fun aPauseIsTheReasonWhateverElseIsWrong() {
        assertEquals(WaitState.PAUSED, decide(isPaused = true, isRunning = false, isStartFailed = true, isSilent = true))
    }

    @Test fun startingUpIsNotCalledStoppedUntilTheGraceEnds() {
        assertEquals(WaitState.STARTING, decide(isRunning = false, waitedMs = 9_999L))
        assertEquals(WaitState.STOPPED, decide(isRunning = false, waitedMs = 10_000L))
    }

    @Test fun aFailedStartOrSilenceIsStopped() {
        assertEquals(WaitState.STOPPED, decide(isStartFailed = true))
        assertEquals(WaitState.STOPPED, decide(isSilent = true))
    }
}

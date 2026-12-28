package app.receptor.broker.ui.screens

import app.receptor.broker.ui.screens.settings.DiagnosticsBusy
import app.receptor.broker.ui.screens.settings.DiagnosticsRun
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiagnosticsRunTest {
    private val answer = CompletableDeferred<Boolean>()
    private var restarts = 0

    private val run = DiagnosticsRun(CoroutineScope(Dispatchers.Unconfined), { answer.await() }, { restarts++; answer.await() })

    @Test fun `a check stays busy until the answer comes`() {
        run.checkAgain()
        assertEquals(DiagnosticsBusy.CHECKING, run.busy)
        assertEquals(0, run.finished)
        answer.complete(true)
        assertNull(run.busy)
        assertEquals(1, run.finished)
        assertFalse(run.hasNoAnswer)
    }

    @Test fun `a restart with no answer says so and can be asked again`() {
        run.restart()
        run.restart()
        answer.complete(false)
        assertEquals(1, restarts)
        assertTrue(run.hasNoAnswer)
        run.restart()
        assertEquals(2, restarts)
    }
}

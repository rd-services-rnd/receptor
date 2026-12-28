package receptor.core.connection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuntimeFailureTest {
    @Test fun `a working Receptor Code has no notice to show`() {
        assertNull(RuntimeNotice.find(null))
    }

    @Test fun `each failure has its own notice, never its detail`() {
        assertEquals(RuntimeNotice.COULDNT_START, RuntimeNotice.find(RuntimeFailure(RuntimeFault.SERVER_START_FAILED, "Server failed: Address already in use")))
        assertEquals(RuntimeNotice.PROBLEM, RuntimeNotice.find(RuntimeFailure(RuntimeFault.BACKGROUND_TASK_FAILED, "Background task failed: boom")))
        assertEquals(RuntimeNotice.RECEPTOR_UNREACHABLE, RuntimeNotice.find(RuntimeFailure(RuntimeFault.BROKER_UNREACHABLE, "can't reach the Receptor broker app")))
    }

    @Test fun `only a server that couldn't start outlasts the next report`() {
        assertFalse(RuntimeFailure(RuntimeFault.SERVER_START_FAILED, "").isClearedByReport)
        assertTrue(RuntimeFailure(RuntimeFault.BACKGROUND_TASK_FAILED, "").isClearedByReport)
        assertTrue(RuntimeFailure(RuntimeFault.BROKER_UNREACHABLE, "").isClearedByReport)
    }
}

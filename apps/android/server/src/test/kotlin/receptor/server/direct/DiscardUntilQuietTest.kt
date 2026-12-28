package receptor.server.direct

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DiscardUntilQuietTest {
    @Test fun `a sender that never stops is given five seconds`() = runTest {
        discardUntilQuiet { delay(300); true }
        assertEquals(5_000, currentTime)
    }

    @Test fun `a sender that goes quiet is given one more second`() = runTest {
        var parts = 3
        discardUntilQuiet { if (parts-- > 0) delay(100) else awaitCancellation(); true }
        assertEquals(1_300, currentTime)
    }

    @Test fun `a sender that closes is given no more time`() = runTest {
        discardUntilQuiet { delay(100); false }
        assertEquals(100, currentTime)
    }
}

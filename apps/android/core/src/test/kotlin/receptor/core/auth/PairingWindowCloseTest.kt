package receptor.core.auth

import receptor.core.Clock
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PairingWindowCloseTest {
    private val window = PairingWindow(Clock { 1_000L })

    @Test fun closingEndsTheGraceThatALeftScreenStarted() {
        window.hold()
        window.release()
        window.closeUnlessHeld()
        assertFalse(window.isOpen())
    }

    @Test fun closingLeavesAWindowThatAnotherScreenHolds() {
        window.hold()
        window.hold()
        window.release()
        window.closeUnlessHeld()
        assertTrue(window.isOpen())
    }
}

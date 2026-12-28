package receptor.core.auth

import receptor.core.Clock
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PairingWindowTest {
    private var now = 1_000_000L
    private val clock = Clock { now }
    private val window = PairingWindow(clock)

    @Test fun isClosedUntilTheConnectScreenOpensIt() {
        assertFalse(window.isOpen())
        window.hold()
        assertTrue(window.isOpen())
    }

    @Test fun staysOpenWhileTheConnectScreenIsShowing() {
        window.hold()
        now += PairingWindow.GRACE_MS * 10
        assertTrue(window.isOpen())
    }

    @Test fun closesAShortWhileAfterTheConnectScreenIsLeft() {
        window.hold()
        window.release()
        now += PairingWindow.GRACE_MS - 1
        assertTrue(window.isOpen())
        now += 1
        assertFalse(window.isOpen())
    }

    @Test fun releasingAClosedWindowLeavesItClosed() {
        window.release()
        assertFalse(window.isOpen())
    }

    @Test fun staysHeldWhileAnotherConnectScreenStillHoldsIt() {
        window.hold()
        window.hold()
        window.release()
        now += PairingWindow.GRACE_MS * 10
        assertTrue(window.isOpen())
        window.release()
        now += PairingWindow.GRACE_MS
        assertFalse(window.isOpen())
    }

    @Test fun holdingAgainAfterLeavingKeepsItOpenPastTheGrace() {
        window.hold()
        window.release()
        window.hold()
        now += PairingWindow.GRACE_MS * 10
        assertTrue(window.isOpen())
    }
}

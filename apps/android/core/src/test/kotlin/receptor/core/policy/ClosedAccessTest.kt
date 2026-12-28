package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class ClosedAccessTest {
    @Test fun aPausedPhoneNamesTheOwnerWhetherOrNotItWasOpened() {
        assertEquals("Sam paused Receptor on the phone", ClosedAccess.findReason(isPaused = true, hasOwnerOpened = true, owner = "Sam"))
        assertEquals("Sam paused Receptor on the phone", ClosedAccess.findReason(isPaused = true, hasOwnerOpened = false, owner = "Sam"))
    }

    @Test fun aPhoneTheOwnerNeverOpenedIsNotSetUp() {
        assertEquals("Receptor hasn't been set up on the phone yet", ClosedAccess.findReason(isPaused = false, hasOwnerOpened = false, owner = "Sam"))
    }

    @Test fun anOpenedPhoneThatIsNotPausedIsOpen() {
        assertEquals(null, ClosedAccess.findReason(isPaused = false, hasOwnerOpened = true, owner = "Sam"))
    }
}

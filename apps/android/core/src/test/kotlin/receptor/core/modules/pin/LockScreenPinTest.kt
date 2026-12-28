package receptor.core.modules.pin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LockScreenPinTest {
    @Test fun `an app PIN does not count as the lock-screen PIN`() {
        assertEquals(LockScreenPin.MISSING, LockScreenPin.from(listed("example.pay")))
        assertEquals(LockScreenPin.SAVED, LockScreenPin.from(listed("example.pay", PinTarget.LOCK_SCREEN)))
    }

    @Test fun `a failed check is not the same as no PIN`() {
        assertEquals(LockScreenPin.UNKNOWN, LockScreenPin.from(SavedPinList.Failed))
        assertEquals(LockScreenPin.NO_PROVIDER, LockScreenPin.from(SavedPinList.NoProvider))
    }

    @Test fun `only Receptor opens the lock-screen page, and only by its exact name`() {
        assertTrue(PinEntryPage.isLockScreen(isOpenedFromReceptor = true, "lock_screen"))
        assertFalse(PinEntryPage.isLockScreen(isOpenedFromReceptor = false, "lock_screen"))
        listOf(null, "", "LOCK_SCREEN", "example.pay", "1234").forEach { assertFalse(PinEntryPage.isLockScreen(isOpenedFromReceptor = true, it)) }
    }

    private fun listed(vararg targets: String) = SavedPinList.Listed(targets.map { PinReply.Listed.Entry(it, ask = true) })
}

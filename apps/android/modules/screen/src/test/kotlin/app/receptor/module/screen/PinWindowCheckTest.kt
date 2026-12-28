package app.receptor.module.screen

import receptor.core.apps.SystemPackages
import kotlin.test.Test
import kotlin.test.assertEquals

class PinWindowCheckTest {
    @Test fun aLockScreenPinPadThatBlocksCaptureCanStillTakeThePin() {
        assertEquals(PinWindowCheck.LOCK_SCREEN, findPinWindowCheck(SystemPackages.SYSTEM_UI, isPhoneLocked = true))
    }

    @Test fun systemUiTakesNoPinOnceThePhoneIsUnlocked() {
        assertEquals(PinWindowCheck.UNLOCKED, findPinWindowCheck(SystemPackages.SYSTEM_UI, isPhoneLocked = false))
    }

    @Test fun anAppMustAllowCaptureBeforeItTakesAPin() {
        assertEquals(PinWindowCheck.CAPTURE, findPinWindowCheck("example.app", isPhoneLocked = false))
        assertEquals(PinWindowCheck.CAPTURE, findPinWindowCheck("example.app", isPhoneLocked = true))
    }
}

package receptor.core.modules.screen

import receptor.core.apps.SystemPackages
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenPinMaskTest {
    @Test fun masksTheAppUntilItLeavesAndRemembersTheTypedField() {
        val mask = ScreenPinMask("example.broker")
        val bounds = Bounds(0, 0, 100, 100)
        val field = Field("example.app:id/pin", "Password", bounds)
        val other = Field(null, "Text", bounds)
        val window = Window(1, WindowType.APPLICATION, "example.app", true, emptyList(), emptyList(), listOf(other))
        mask.save("example.app", field)
        mask.handleFront(SystemPackages.SYSTEM_UI)
        mask.handleFront("example.broker")
        assertTrue(mask.isMasked("example.app", other))
        assertTrue(mask.hasMaskedFields(window))
        mask.handleFront("example.other")
        assertFalse(mask.isMasked("example.app", other))
        assertFalse(mask.hasMaskedFields(window))
        assertTrue(mask.isMasked("example.app", field.copy(bounds = Bounds(5, 5, 100, 100))))
        assertTrue(mask.hasMaskedFields(window.copy(fields = listOf(field))))
    }

    @Test fun aLockScreenEntryKeepsTheAppMaskAndLeavesSystemUiWindowsAlone() {
        val mask = ScreenPinMask("example.broker")
        val bounds = Bounds(0, 0, 100, 100)
        val field = Field("example.app:id/pin", "Password", bounds)
        val other = Field(null, "Text", bounds)
        mask.save("example.app", field)
        mask.save(SystemPackages.SYSTEM_UI, Field("com.android.systemui:id/pinEntry", "PIN", bounds))
        mask.handleFront("example.app")
        assertTrue(mask.isMasked("example.app", other))
        assertFalse(mask.hasMaskedFields(Window(2, WindowType.SYSTEM, SystemPackages.SYSTEM_UI, false, emptyList(), emptyList())))
        assertFalse(mask.isMasked(SystemPackages.SYSTEM_UI, other))
    }
}

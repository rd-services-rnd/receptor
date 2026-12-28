package app.receptor.uikit.control

import app.receptor.uikit.page.NestedControlState
import app.receptor.uikit.page.toNestedControlState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DisabledControlsTest {
    @Test fun `an enabled row with an enabled control acts and is not dimmed twice`() {
        assertEquals(NestedControlState(isActive = true, isDimmed = false), toNestedControlState(isRowEnabled = true, isControlEnabled = true))
    }

    @Test fun `a control that is off inside an enabled row dims itself and does not act`() {
        assertEquals(NestedControlState(isActive = false, isDimmed = true), toNestedControlState(isRowEnabled = true, isControlEnabled = false))
    }

    @Test fun `a control inside a disabled row does not act and leaves the dimming to the row`() {
        assertEquals(NestedControlState(isActive = false, isDimmed = false), toNestedControlState(isRowEnabled = false, isControlEnabled = true))
        assertEquals(NestedControlState(isActive = false, isDimmed = false), toNestedControlState(isRowEnabled = false, isControlEnabled = false))
    }

    @Test fun `a control that cannot act keeps its taps from the row beneath it`() {
        assertTrue(swallowsTaps(isEnabled = false))
        assertFalse(swallowsTaps(isEnabled = true))
    }

    @Test fun `a disabled control fades to the disabled level and an enabled one does not fade`() {
        assertEquals(DISABLED_ALPHA, toEnabledAlpha(isEnabled = false))
        assertEquals(1f, toEnabledAlpha(isEnabled = true))
    }

    @Test fun `a disabled row with a disabled control is dimmed once`() {
        val row = toEnabledAlpha(isEnabled = false)
        val control = toNestedControlState(isRowEnabled = false, isControlEnabled = false)
        assertEquals(DISABLED_ALPHA, row * toEnabledAlpha(!control.isDimmed))
    }
}

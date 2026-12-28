package app.receptor.uikit.page

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListRowUsableTest {
    private val offSwitch = Trailing.Switch(checked = false, enabled = false) {}
    private val onSwitch = Trailing.Switch(checked = true) {}

    @Test fun `a row whose only control is a disabled switch reads as disabled`() {
        assertFalse(isListRowUsable(offSwitch, enabled = true, hasClick = false))
    }

    @Test fun `a row toggled by an enabled switch reads as enabled`() {
        assertTrue(isListRowUsable(onSwitch, enabled = true, hasClick = false))
    }

    @Test fun `a disabled row reads as disabled whatever its switch`() {
        assertFalse(isListRowUsable(onSwitch, enabled = false, hasClick = false))
    }

    @Test fun `a row with its own click keeps its own state when its switch is disabled`() {
        assertTrue(isListRowUsable(offSwitch, enabled = true, hasClick = true))
    }

    @Test fun `a row without a switch follows its own state`() {
        assertTrue(isListRowUsable(Trailing.Edit, enabled = true, hasClick = true))
        assertFalse(isListRowUsable(null, enabled = false, hasClick = false))
    }
}

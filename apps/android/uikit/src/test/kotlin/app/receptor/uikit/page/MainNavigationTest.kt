package app.receptor.uikit.page

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MainNavigationTest {
    @Test fun `only the selected tab shows its filled icon`() {
        assertEquals(2, MainNavigationItem("Home", icon = 1, selectedIcon = 2, isSelected = true).shownIcon)
        assertEquals(1, MainNavigationItem("Home", icon = 1, selectedIcon = 2, isSelected = false).shownIcon)
    }

    @Test fun `an upright phone keeps its tabs along the bottom`() {
        assertFalse(hasSideRail(411.dp))
        assertFalse(hasSideRail(599.dp))
    }

    @Test fun `a tablet or a phone on its side has a side rail`() {
        assertTrue(hasSideRail(600.dp))
        assertTrue(hasSideRail(914.dp))
    }
}

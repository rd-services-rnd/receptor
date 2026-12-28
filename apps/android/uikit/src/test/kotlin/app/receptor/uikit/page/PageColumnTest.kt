package app.receptor.uikit.page

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PageColumnTest {
    @Test fun aPhoneUsesItsWholeWidth() {
        assertEquals(0.dp, toColumnSide(411.dp))
        assertEquals(0.dp, toColumnSide(640.dp))
    }

    @Test fun aWideWindowCentresTheColumn() {
        assertEquals(320.dp, toColumnSide(1_280.dp))
    }

    @Test fun buttonsStayPinnedOnAnUprightPhone() {
        assertTrue(hasRoomForPinnedButtons(850.dp, fontScale = 1f))
        assertTrue(hasRoomForPinnedButtons(850.dp, fontScale = 1.5f))
    }

    @Test fun buttonsScrollOnAShortWindowOrWithVeryLargeText() {
        assertFalse(hasRoomForPinnedButtons(411.dp, fontScale = 1f))
        assertFalse(hasRoomForPinnedButtons(850.dp, fontScale = 2f))
    }
}

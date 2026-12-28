package app.receptor.uikit.page

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroupTest {
    private val outer = 20.dp
    private val inner = 4.dp

    @Test fun `the only row in a group is rounded on every corner`() {
        assertEquals(RoundedCornerShape(outer), toRowShape(RowPlace.InGroup(index = 0, count = 1)))
    }

    @Test fun `rows are rounded where they meet the edge of their group`() {
        assertEquals(RoundedCornerShape(outer, outer, inner, inner), toRowShape(RowPlace.InGroup(index = 0, count = 3)))
        assertEquals(RoundedCornerShape(inner), toRowShape(RowPlace.InGroup(index = 1, count = 3)))
        assertEquals(RoundedCornerShape(inner, inner, outer, outer), toRowShape(RowPlace.InGroup(index = 2, count = 3)))
    }

    @Test fun `a row outside a group is rounded on every corner`() {
        assertEquals(RoundedCornerShape(outer), toRowShape(RowPlace.OnItsOwn))
    }

    @Test fun `values and pills move below the text only at large text sizes`() {
        assertFalse(isRowStacked(1f))
        assertFalse(isRowStacked(1.3f))
        assertTrue(isRowStacked(1.5f))
        assertTrue(isRowStacked(2f))
    }
}

package app.receptor.uikit.sheet

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalMaterial3Api::class)
class SheetTest {
    @Test fun aSheetNeverStopsHalfOpen() {
        assertEquals(setOf(SheetValue.Hidden, SheetValue.Expanded), fullHeightOnly)
    }

    @Test fun aSheetThatCannotBeDismissedRefusesOnlyToHide() {
        assertEquals(
            listOf(SheetValue.Expanded, SheetValue.PartiallyExpanded),
            SheetValue.entries.filter { canSheetSettleAt(it, isDismissible = false) },
        )
        assertEquals(SheetValue.entries.toList(), SheetValue.entries.filter { canSheetSettleAt(it, isDismissible = true) })
    }
}

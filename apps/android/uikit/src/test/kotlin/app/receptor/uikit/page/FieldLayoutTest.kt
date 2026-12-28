package app.receptor.uikit.page

import app.receptor.uikit.theme.Dimens
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class FieldLayoutTest {
    private val sheetWidth = 328.dp

    @Test fun `a single field keeps the standard label column until its label leaves no gap`() {
        assertEquals(FieldLayout.Beside(Dimens.fieldLabel), FieldLayout.forOne(96.dp, fontScale = 1f))
        assertEquals(FieldLayout.Stacked, FieldLayout.forOne(97.dp, fontScale = 1f))
    }

    @Test fun `a list with short labels keeps the standard label column`() {
        assertEquals(FieldLayout.Beside(Dimens.fieldLabel), FieldLayout.forList(widestLabel = 60.dp, listWidth = sheetWidth, fontScale = 1f))
    }

    @Test fun `a list widens one label column for its longest label so every row lines up`() {
        assertEquals(FieldLayout.Beside(120.dp), FieldLayout.forList(widestLabel = 112.dp, listWidth = sheetWidth, fontScale = 1f))
    }

    @Test fun `a list stacks every row when its longest label would crowd the values`() {
        assertEquals(FieldLayout.Stacked, FieldLayout.forList(widestLabel = 140.dp, listWidth = sheetWidth, fontScale = 1f))
    }

    @Test fun `a narrow list keeps the standard label column for short labels`() {
        assertEquals(FieldLayout.Beside(Dimens.fieldLabel), FieldLayout.forList(widestLabel = 60.dp, listWidth = 200.dp, fontScale = 1f))
    }

    @Test fun `at large text a list puts every label above its value`() {
        assertEquals(FieldLayout.Stacked, FieldLayout.forList(widestLabel = 60.dp, listWidth = sheetWidth, fontScale = 2f))
    }
}

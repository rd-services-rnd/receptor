package app.receptor.uikit.drawing

import androidx.compose.ui.unit.dp
import app.receptor.uikit.theme.Dimens
import kotlin.test.Test
import kotlin.test.assertEquals

class DrawingSizeTest {
    @Test fun `a drawing shrinks as the screen gets shorter`() {
        assertEquals(Dimens.drawingTall, toDrawingHeight(900.dp, fontScale = 1f))
        assertEquals(Dimens.drawing, toDrawingHeight(899.dp, fontScale = 1f))
        assertEquals(Dimens.drawingShort, toDrawingHeight(699.dp, fontScale = 1f))
        assertEquals(Dimens.drawingSmall, toDrawingHeight(479.dp, fontScale = 1f))
    }

    @Test fun `larger text leaves less room for a drawing`() {
        assertEquals(Dimens.drawingSmall, toDrawingHeight(900.dp, fontScale = 2f))
    }

    @Test fun `a page that asks for a taller drawing gets it only on a tall screen`() {
        assertEquals(Dimens.drawingHero, toDrawingHeight(900.dp, fontScale = 1f, Dimens.drawingHero))
        assertEquals(Dimens.drawing, toDrawingHeight(899.dp, fontScale = 1f, Dimens.drawingHero))
    }
}

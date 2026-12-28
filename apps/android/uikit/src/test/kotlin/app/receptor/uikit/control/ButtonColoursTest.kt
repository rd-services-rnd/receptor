package app.receptor.uikit.control

import androidx.compose.material3.ButtonColors
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

class ButtonColoursTest {
    private val colours = ButtonColors(Color.Blue, Color.White, Color.Gray, Color.Black)

    @Test fun `a button waiting to be ready keeps its own colours`() {
        val waiting = colours.withFullColourWhileDisabledIf(true)
        assertEquals(Color.Blue, waiting.disabledContainerColor)
        assertEquals(Color.White, waiting.disabledContentColor)
    }

    @Test fun `a button that is off uses Material's disabled colours`() {
        assertEquals(colours, colours.withFullColourWhileDisabledIf(false))
    }
}

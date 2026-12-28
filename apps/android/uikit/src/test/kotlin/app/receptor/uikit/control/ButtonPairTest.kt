package app.receptor.uikit.control

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ButtonPairTest {
    @Test fun `two buttons stack as soon as one label needs more than its half`() {
        assertFalse(isButtonPairStacked(listOf(100, 146), width = 300, gap = 8))
        assertTrue(isButtonPairStacked(listOf(100, 147), width = 300, gap = 8))
        assertTrue(isButtonPairStacked(listOf(147, 100), width = 300, gap = 8))
    }
}

package app.receptor.module.screen

import receptor.core.modules.screen.Point
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActingIndicatorTest {
    @Test fun theCardBlocksOnlyItsOnScreenRectangle() {
        fun covers(x: Int, y: Int) = ActingIndicator.covers(Point(x, y), left = 98, top = 156, width = 884, height = 126)

        assertTrue(covers(98, 156))
        assertTrue(covers(820, 220))
        assertTrue(covers(981, 281))
        assertFalse(covers(0, 0))
        assertFalse(covers(97, 220))
        assertFalse(covers(820, 155))
        assertFalse(covers(982, 220))
        assertFalse(covers(820, 282))
    }
}

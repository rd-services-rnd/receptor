package app.receptor.uikit.touch

import android.view.MotionEvent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CoveredTouchesTest {
    private val touches = CoveredTouches()

    @Test fun `a touch through a window that covers it is ignored`() {
        assertTrue(touches.shouldIgnore(MotionEvent.FLAG_WINDOW_IS_OBSCURED))
        assertTrue(touches.hasIgnoredTouch)
    }

    @Test fun `a touch beside a window that covers part of the page is ignored`() {
        assertTrue(touches.shouldIgnore(MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))
        assertTrue(touches.hasIgnoredTouch)
    }

    @Test fun `a clear touch counts and takes the notice away`() {
        touches.shouldIgnore(MotionEvent.FLAG_WINDOW_IS_OBSCURED)
        assertFalse(touches.shouldIgnore(0))
        assertFalse(touches.hasIgnoredTouch)
    }
}

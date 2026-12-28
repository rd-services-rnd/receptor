package receptor.core.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class UnlockSwipeTest {
    @Test fun fourSwipesUpAreTriedInOrderEachAtItsShareOfTheScreen() {
        val widths = (0..4096 step 31).toList() + listOf(-1, Int.MIN_VALUE, Int.MAX_VALUE, 1080, 1440)
        val heights = (0..4096 step 47).toList() + listOf(-1, Int.MIN_VALUE, Int.MAX_VALUE, 1920, 2560)
        for (width in widths) for (height in heights) {
            val w = width.toFloat()
            val h = height.toFloat()
            val expected = listOf(
                UnlockSwipe(0.2f * w, 0.70f * h, 0.20f * h, 300),
                UnlockSwipe(0.5f * w, 0.60f * h, 0.15f * h, 300),
                UnlockSwipe(0.8f * w, 0.72f * h, 0.20f * h, 300),
                UnlockSwipe(0.5f * w, 0.85f * h, 0.30f * h, 500),
            )
            assertEquals(expected, UnlockSwipe.listPathsAvoidingFingerprintSensor(width, height), "$width x $height")
        }
    }
}

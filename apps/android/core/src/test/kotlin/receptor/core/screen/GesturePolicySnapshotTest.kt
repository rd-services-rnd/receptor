package receptor.core.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class GesturePolicySnapshotTest {
    @Test fun `a screen gesture is held back over Receptor unless it may answer itself, and an unlock gesture never is`() {
        for (isShowing in listOf(false, true)) for (canAnswerItself in listOf(false, true)) {
            assertEquals(!isShowing || canAnswerItself, GesturePolicy.SCREEN.allowsDispatch(isShowing) { canAnswerItself })
            assertEquals(true, GesturePolicy.UNLOCK.allowsDispatch(isShowing) { canAnswerItself })
        }
    }

    @Test fun `a screen gesture lasts 1 ms to 60 s, and an unlock gesture keeps its duration`() {
        val screenDurations = mapOf(
            Long.MIN_VALUE to 1L, -1L to 1L, 0L to 1L, 1L to 1L, 49L to 49L, 50L to 50L, 60L to 60L, 300L to 300L, 800L to 800L,
            59_999L to 59_999L, 60_000L to 60_000L, 60_001L to 60_000L, Long.MAX_VALUE to 60_000L,
        )
        for ((askedMs, lastsMs) in screenDurations) {
            assertEquals(lastsMs, GesturePolicy.SCREEN.toDurationMs(askedMs))
            assertEquals(askedMs, GesturePolicy.UNLOCK.toDurationMs(askedMs))
        }
    }
}

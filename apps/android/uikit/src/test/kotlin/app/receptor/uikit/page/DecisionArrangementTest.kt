package app.receptor.uikit.page

import kotlin.test.Test
import kotlin.test.assertEquals

class DecisionArrangementTest {
    @Test fun aLongDecisionIsCentred() {
        assertEquals(50, toSpaceAbove(room = 1_000, content = 900))
    }

    @Test fun aMiddlingDecisionStartsNearTheTop() {
        assertEquals(180, toSpaceAbove(room = 1_000, content = 500))
        assertEquals(180, toSpaceAbove(room = 1_000, content = 400))
    }

    @Test fun aShortResultIsCentred() {
        assertEquals(400, toSpaceAbove(room = 1_000, content = 200))
    }

    @Test fun anOverflowingDecisionStartsAtTheTop() {
        assertEquals(0, toSpaceAbove(room = 1_000, content = 1_400))
    }
}

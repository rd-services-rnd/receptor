package app.receptor.uikit.page

import kotlin.test.Test
import kotlin.test.assertContentEquals

class SpreadPageArrangementTest {
    @Test fun `unused space sits above the buttons at the bottom`() {
        assertContentEquals(intArrayOf(0, 100, 900), toPositionsWithLastAtBottom(room = 1_000, intArrayOf(100, 300, 100)))
    }

    @Test fun `a page with no room to spare keeps its order without gaps`() {
        assertContentEquals(intArrayOf(0, 100, 900), toPositionsWithLastAtBottom(room = 700, intArrayOf(100, 800, 100)))
    }
}

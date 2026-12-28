package app.receptor.broker.health

import kotlin.test.Test
import kotlin.test.assertEquals

class UndoSentenceTest {
    @Test fun `a full undo names every entry it put back`() {
        assertEquals("Put back a weight entry", buildUndoSentence(buildUndo("deleted", restored = 1, lost = 0)))
        assertEquals("Put back 5 weight entries", buildUndoSentence(buildUndo("deleted", restored = 5, lost = 0)))
        assertEquals("Put back 5 weight entries an agent changed", buildUndoSentence(buildUndo("changed", restored = 5, lost = 0)))
        assertEquals("Removed 5 weight entries an agent added", buildUndoSentence(buildUndo("added", restored = 5, lost = 0)))
    }

    @Test fun `a partial undo says how many of the requested entries it put back`() {
        assertEquals("Put back 3 of 5 weight entries", buildUndoSentence(buildUndo("deleted", restored = 3, lost = 2)))
        assertEquals("Put back 1 of 5 weight entries an agent changed", buildUndoSentence(buildUndo("changed", restored = 1, lost = 4)))
        assertEquals("Removed 3 of 5 weight entries an agent added", buildUndoSentence(buildUndo("added", restored = 3, lost = 2)))
    }

    private fun buildUndo(kind: String, restored: Int, lost: Int): HealthStore.Undo {
        val items = List(restored) { buildItem(it, known = true) } + List(lost) { buildItem(restored + it, known = false) }
        return HealthStore.Undo("undo-1", 0L, kind, items, undone = false)
    }

    private fun buildItem(index: Int, known: Boolean) = HealthStore.Item("weight", "record-$index", null, "connection-1", known)
}

package app.receptor.broker.health

import kotlin.test.Test
import kotlin.test.assertEquals

class HealthUndoOrderTest {
    @Test fun `an entry written twice in one call goes back through its first version to nothing`() {
        val added = buildItem("same", before = null)
        val changed = buildItem("same", before = mapOf("kg" to "82"))
        val other = buildItem("other", before = null)

        assertEquals(listOf(changed, other, added), buildUndo(added, other, changed).listLatestFirst())
    }

    @Test fun `an entry whose earlier version is unknown is left as it is`() {
        val unknown = buildItem("lost", before = null, known = false)
        val known = buildItem("kept", before = null)

        assertEquals(listOf(known), buildUndo(known, unknown).listLatestFirst())
    }

    private fun buildUndo(vararg items: HealthStore.Item) = HealthStore.Undo("undo-1", 0L, "changed", items.toList(), undone = false)

    private fun buildItem(id: String, before: Map<String, String>?, known: Boolean = true) =
        HealthStore.Item("weight", id, before, "connection-1", known)
}

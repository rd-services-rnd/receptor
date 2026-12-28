package receptor.core.activity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ActivityItemTest {
    private val stored = mapOf(
        ActivityItem.File("/storage/emulated/0/Download/a.pdf", "stamp") to """{"type":"file","path":"/storage/emulated/0/Download/a.pdf","stamp":"stamp"}""",
        ActivityItem.SharedFile("shared/Notes/a.txt") to """{"type":"shared_file","path":"shared/Notes/a.txt"}""",
        ActivityItem.SharedPhoto("p1", "/copy.jpg") to """{"type":"shared_photo","id":"p1","copyPath":"/copy.jpg"}""",
        ActivityItem.SavedMedia("content://media/1") to """{"type":"saved_media","uri":"content://media/1"}""",
        ActivityItem.Contact(7) to """{"type":"contact","id":7}""",
        ActivityItem.Event(9) to """{"type":"event","id":9}""",
    )

    @Test fun `every kind of item keeps its stored form`() {
        stored.forEach { (item, text) ->
            assertEquals(text, item.toStored())
            assertEquals(item, ActivityItem.parse(text) { error(it) })
        }
    }

    @Test fun `an item that can't be read is recorded without its content`() {
        val failures = mutableListOf<String>()
        assertNull(ActivityItem.parse("""{"type":"private name"}""", failures::add))
        assertEquals(listOf("Invalid stored activity item"), failures)
    }
}

package receptor.core.prefs

import kotlin.test.Test
import kotlin.test.assertEquals

class StoredPeopleTest {
    private val ada = StoredPerson("Ada", "+61400000001")
    private val bo = StoredPerson("bo", "+61400000002")

    @Test fun peopleAreStoredByNameIgnoringCaseAndReadBackAsStored() {
        val stored = StoredPeople.toStored(listOf(bo, ada))
        assertEquals("""[{"name":"Ada","number":"+61400000001"},{"name":"bo","number":"+61400000002"}]""", stored)
        val failures = mutableListOf<String>()
        assertEquals(listOf(ada, bo), StoredPeople.parse(stored) { failures += it })
        assertEquals(emptyList(), failures)
    }

    @Test fun anAbsentOrBlankListIsNoPeopleAndRecordsNothing() {
        val failures = mutableListOf<String>()
        assertEquals(emptyList(), StoredPeople.parse(null) { failures += it })
        assertEquals(emptyList(), StoredPeople.parse(" ") { failures += it })
        assertEquals(emptyList(), failures)
    }

    @Test fun anUnreadableListIsNoPeopleAndIsRecorded() {
        val failures = mutableListOf<String>()
        listOf("{", """{"name":"Ada"}""", """[{"name":"Ada"}]""").forEach {
            assertEquals(emptyList(), StoredPeople.parse(it) { message -> failures += message })
        }
        assertEquals(List(3) { "Invalid stored people list" }, failures)
    }
}

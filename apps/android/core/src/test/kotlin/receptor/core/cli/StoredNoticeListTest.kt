package receptor.core.cli

import kotlinx.serialization.Serializable
import receptor.core.prefs.StoredNoticeList
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredNoticeListTest {
    @Serializable
    private data class Notice(val key: String, val kind: String, val connectionId: String = "", val subject: String = "", val text: String = "", val at: Long)

    @Test fun noticesKeepDefaultsUnknownKindsAndWholeListFailure() {
        val cases = listOf(null to emptyList(), "[]" to emptyList(),
            "[{\"key\":\"k\",\"kind\":\"future\",\"at\":-1,\"future\":true}]" to listOf(Notice("k", "future", at = -1)),
            "[{\"key\":\"k\",\"kind\":\"future\",\"at\":0},{\"key\":\"k\",\"kind\":\"future\",\"at\":1}]" to listOf(Notice("k", "future", at = 0), Notice("k", "future", at = 1)),
            "" to emptyList(), "null" to emptyList(), "{}" to emptyList(), "[{}]" to emptyList(),
            "[{\"key\":\"k\",\"kind\":\"future\",\"at\":0},{}]" to emptyList())
        for ((stored, expected) in cases) assertEquals(expected, StoredNoticeList.parse(stored, Notice.serializer()) {})
    }

    @Test fun malformedListsRecordOneStableEventWithoutNoticeText() {
        val events = mutableListOf<String>()
        assertEquals(emptyList(), StoredNoticeList.parse("[{}]", Notice.serializer(), events::add))
        assertEquals(listOf("Invalid stored notices"), events)
    }
}

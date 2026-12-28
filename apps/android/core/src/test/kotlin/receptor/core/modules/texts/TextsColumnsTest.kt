package receptor.core.modules.texts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextsColumnsTest {
    @Test fun `every message uri gets the columns Android keeps for a text`() {
        for (uri in listOf("content://sms", "content://sms/", "content://sms/inbox", "content://sms/sent", "content://sms/draft", "content://sms/12", "content://sms/conversations/3")) {
            assertEquals(TextsColumns.messages, TextsColumns.toDefaultProjection(uri), uri)
        }
    }

    @Test fun `the conversations uri gets the thread columns`() {
        for (uri in listOf("content://sms/conversations", "content://sms/conversations/")) {
            assertEquals(listOf("thread_id", "msg_count", "snippet"), TextsColumns.toDefaultProjection(uri), uri)
        }
    }

    @Test fun `each default list is distinct and fits one query`() {
        for (columns in listOf(TextsColumns.messages, TextsColumns.conversations)) {
            assertEquals(columns.size, columns.toSet().size)
            assertTrue(columns.size <= TextsLimits.QUERY_MAX_COLUMNS)
            TextsRequest.Query("content://sms", columns, null, emptyList(), 1)
        }
    }

    @Test fun `integer columns come back as numbers and text columns do not`() {
        val numbers = (TextsColumns.messages + TextsColumns.conversations).filter(TextsColumns::isNumeric)
        assertEquals(
            setOf("_id", "thread_id", "person", "date", "date_sent", "protocol", "read", "status", "type", "reply_path_present", "locked", "sub_id", "error_code", "seen", "msg_count"),
            numbers.toSet(),
        )
        assertTrue(listOf("address", "subject", "body", "service_center", "creator", "snippet").none(TextsColumns::isNumeric))
    }
}

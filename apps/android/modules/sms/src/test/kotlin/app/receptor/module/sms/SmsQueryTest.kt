package app.receptor.module.sms

import receptor.core.modules.ModuleProtocol
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsLimits
import receptor.core.modules.texts.TextsRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmsQueryTest {
    @Test fun `only unadorned SMS provider URIs and named columns are accepted`() {
        assertEquals("content://sms/inbox", request().uri)
        for (uri in listOf("content://mms", "content://0@sms", "content://sms:12", "content://sms?x=1", "content://sms#draft", "content://%73ms")) {
            assertFails(uri) { request(uri) }
        }
        for (columns in listOf(emptyList(), listOf("body", "body"), listOf("body AS text"), listOf("*"))) {
            assertFails(columns.toString()) { request(columns = columns) }
        }
    }

    @Test fun `selection binds arguments and rejects statements and unmatched parameters`() {
        assertNull(SmsSelection.parse(null, 0))
        assertEquals("(date > ? AND body LIKE '?%') OR read = 0", SmsSelection.parse("(date > ? AND body LIKE '?%') OR read = 0", 1))
        for (selection in listOf("", "address = ?2", "address = ?", "date = (SELECT date FROM inbox)", "read=0 --", "read=0; SELECT 1", "(read=0")) {
            assertFails(selection) { SmsSelection.parse(selection, 0) }
        }
        assertFails { SmsSelection.parse(null, 1) }
    }

    @Test fun `rows stop at the complete row before the encoded byte limit`() {
        val query = request()
        val overlong = "🙃".repeat(TextsLimits.QUERY_CELL_MAX_CODE_POINTS + 1)
        val result = QueryRows.read(query) { mapOf("body" to overlong) }
        assertEquals(7, result.rows.size)
        assertTrue(result.rows.all { it.getValue("body") == overlong.dropLast(2) })
        val encoded = TextsCall.QUERY.encodeReply(result)
        assertTrue(encoded.toByteArray().size <= ModuleProtocol.REPLY_MAX_BYTES)
        assertEquals(result.rows, TextsCall.QUERY.parseReply(encoded, query).rows)
        assertEquals(listOf(mapOf("body" to null)), QueryRows.read(request(limit = 1)) { mapOf("body" to null) }.rows)
    }

    private fun request(uri: String = "content://sms/inbox", columns: List<String> = listOf("body"), limit: Int = 100) =
        TextsRequest.Query(uri, columns, null, emptyList(), limit)
}

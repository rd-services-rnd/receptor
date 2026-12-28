package receptor.core.cli

import kotlinx.serialization.json.JsonPrimitive
import receptor.core.audit.StoredAuditDetail
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredAuditDetailTest {
    @Test fun onlyLeadingBracesStartJsonAndFieldsKeepPrimitiveContent() {
        val cases = listOf("plain", "", " {}", "\n{}", "[]", "null", "{bad", "{}", "{\"call\":null,\"cmd\":true,\"line\":123,\"reason\":[]}", "{\"call\":\"first\",\"call\":\"last\"}")
        val expected = listOf(null, null, null, null, null, null, null, emptyMap(), mapOf("call" to "null", "cmd" to "true", "line" to "123", "reason" to null), mapOf("call" to "last"))
        for ((index, stored) in cases.withIndex()) {
            val input = StoredAuditDetail.parse(stored) {}
            val json = (input as? StoredAuditDetail.Fields)?.values
            assertEquals(expected[index], json?.mapValues { (_, value) -> (value as? JsonPrimitive)?.content })
        }
    }

    @Test fun malformedJsonRecordsOneStableEventAndPlainTextDoesNot() {
        val events = mutableListOf<String>()
        assertEquals(StoredAuditDetail.Plain, StoredAuditDetail.parse("plain", events::add))
        assertEquals(StoredAuditDetail.Invalid, StoredAuditDetail.parse("{private", events::add))
        assertEquals(listOf("Invalid stored audit detail"), events)
        val input = StoredAuditDetail.parse("{\"call\":null,\"line\":true,\"cmd\":[]}", events::add)
        assertEquals("null", input.findPrimitiveContent("call"))
        assertEquals("true", input.findPrimitiveContent("line"))
        assertEquals(null, input.findPrimitiveContent("cmd"))
    }
}

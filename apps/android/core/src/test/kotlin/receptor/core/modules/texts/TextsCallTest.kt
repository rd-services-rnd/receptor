package receptor.core.modules.texts

import receptor.core.modules.ModuleProtocol
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull

class TextsCallTest {
    @Test fun `send preserves unicode at the code point limits`() {
        val call = TextsCall.SEND
        val to = "📱".repeat(TextsLimits.ADDRESS_MAX_CODE_POINTS)
        val body = "🙂".repeat(TextsLimits.BODY_MAX_CODE_POINTS)
        val parsed = call.parseRequest(call.encodeRequest(TextsRequest.Send(to, body)))
        assertEquals(to, parsed.to)
        assertEquals(body, parsed.body)
        assertEquals("{}", call.encodeReply(TextsReply.Empty))
        assertFails { TextsRequest.Send(to + "x", body) }
        assertFails { TextsRequest.Send(to, body + "x") }
        assertFails { TextsRequest.Send("", body) }
        assertFails { TextsRequest.Send(to, "") }
    }

    @Test fun `query validates arguments and the shape of returned rows`() {
        val call = TextsCall.QUERY
        val request = TextsRequest.Query("content://sms/inbox", listOf("body", "address"), null, emptyList(), 1)
        val json = call.encodeRequest(request)
        assertNull(call.parseRequest(json).selection)
        assertEquals(request.projection, call.parseRequest(json).projection)
        assertFails { call.parseRequest(json.replace("\"selection\":null,", "")) }
        assertFails { call.parseRequest(json.replace("\"limit\":1", "\"limit\":\"1\"")) }
        assertFails { call.parseRequest(json.replace("\"body\",\"address\"", "\"body\",\"body\"")) }
        assertFails { call.parseRequest(json.replace("\"limit\":1", "\"limit\":101")) }
        assertEquals(listOf(mapOf("body" to "Text", "address" to null)), call.parseReply(
            """{"rows":[{"body":"Text","address":null}]}""", request,
        ).rows)
        assertFails { call.parseReply("""{"rows":[{"body":1,"address":null}]}""", request) }
        assertFails { call.parseReply("""{"rows":[{"body":"Text"}]}""", request) }
        assertFails { call.parseReply("""{"rows":[{"body":"A","address":null},{"body":"B","address":null}]}""", request) }
        assertFails { call.parseReply("""{"rows":[{"body":"${"x".repeat(TextsLimits.QUERY_CELL_MAX_CODE_POINTS + 1)}","address":null}]}""", request) }
        assertFails { call.parseReply("""{"rows":[]}""" + " ".repeat(ModuleProtocol.REPLY_MAX_BYTES), request) }
        assertFails { call.parseRequest(json + " ".repeat(ModuleProtocol.REQUEST_MAX_BYTES)) }
    }

    @Test fun `watch accepts an empty request and validates typed events within the byte cap`() {
        val watch = TextsCall.WATCH
        assertEquals(TextsRequest.Empty, watch.parseRequest("{}"))
        assertFails { watch.parseRequest("""{"unexpected":true}""") }
        assertEquals(TextsReply.Empty, watch.parseReply("{}", TextsRequest.Empty))
        val codec = checkNotNull(watch.callback)
        val json = codec.encode(TextsEvent.Received("+61000000000", "Hi 🙂", Long.MAX_VALUE))
        val event = codec.parse(json)
        assertEquals("+61000000000", event.from)
        assertEquals("Hi 🙂", event.body)
        assertEquals(Long.MAX_VALUE, event.receivedMs)
        assertFails { codec.parse(json.replace(Long.MAX_VALUE.toString(), "\"42\"")) }
        assertFails { codec.parse(json.replace(Long.MAX_VALUE.toString(), "-1")) }
        assertFails { codec.parse(json + " ".repeat(ModuleProtocol.EVENT_MAX_BYTES)) }
        assertFails { codec.encode(TextsEvent.Received("Example", "🙂".repeat(TextsLimits.BODY_MAX_CODE_POINTS), 0)) }
    }

    @Test fun `query sorts only by column names with an optional direction`() {
        val call = TextsCall.QUERY
        fun request(sort: String?) = TextsRequest.Query("content://sms/inbox", listOf("body"), null, emptyList(), 1, sort)
        for (sort in listOf("date", "date DESC", "date desc, _id ASC", "thread_id  asc,date")) {
            val parsed = call.parseRequest(call.encodeRequest(request(sort)))
            assertEquals(sort, parsed.sortOrder)
        }
        assertNull(call.parseRequest(call.encodeRequest(request(null))).sortOrder)
        assertFalse(call.encodeRequest(request(null)).contains("sortOrder"))
        val unsafe = listOf(
            "", " ", ",", "date,", "date DESC DESC", "date DESCENDING", "date; drop table sms", "(select 1)", "date COLLATE NOCASE",
            "date -- x", "1", "date DESC,, _id", "date\tDESC", "body || 'x'", "date DESC LIMIT 1", "a.b",
            List(TextsLimits.QUERY_MAX_COLUMNS + 1) { "c$it" }.joinToString(","),
        )
        for (sort in unsafe) assertFails(sort) { request(sort) }
        assertFails { call.parseRequest("""{"uri":"content://sms","projection":["body"],"selection":null,"selectionArgs":[],"limit":1,"sortOrder":"date;"}""") }
        assertFails { call.parseRequest("""{"uri":"content://sms","projection":["body"],"selection":null,"selectionArgs":[],"limit":1,"sortOrder":5}""") }
        TextsRequest.Query("content://sms", listOf("body"), null, emptyList(), 1, List(TextsLimits.QUERY_MAX_COLUMNS) { "c$it" }.joinToString(","))
    }
}

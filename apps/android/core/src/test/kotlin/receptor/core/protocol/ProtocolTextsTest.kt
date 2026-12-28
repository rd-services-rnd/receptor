package receptor.core.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsEvent
import receptor.core.modules.texts.TextsLimits
import receptor.core.modules.texts.TextsRefusal
import receptor.core.modules.texts.TextsReply
import receptor.core.modules.texts.TextsRequest
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolTextsTest {
    private val file = ProtocolFiles.getObject("modules.json")
    private val transport = file.getValue("transport").jsonObject
    private val texts = file.getValue("interfaces").jsonObject.getValue(Standard.TEXTS.version.key).jsonObject

    @Test fun `Texts calls match the pinned transport and limits`() {
        val calls = texts.getValue("calls").jsonObject
        assertEquals(TextsCall.entries.map { it.key }.toSet(), calls.keys)
        for (call in TextsCall.entries) {
            val spec = calls.getValue(call.key).jsonObject
            assertEquals(call.code, spec.getValue("code").jsonPrimitive.int)
            assertEquals(call.tier.key, spec.getValue("tier").jsonPrimitive.content)
            assertEquals(call.deadlineMs.toInt(), (spec["timeoutMs"] ?: transport.getValue("callTimeoutMs")).jsonPrimitive.int)
            assertEquals(call.callback != null, spec["takesBinder"]?.jsonPrimitive?.boolean ?: false)
        }
        assertEquals(mapOf(
            "addressMaxCodePoints" to TextsLimits.ADDRESS_MAX_CODE_POINTS,
            "bodyMaxCodePoints" to TextsLimits.BODY_MAX_CODE_POINTS,
            "queryMaxRows" to TextsLimits.QUERY_MAX_ROWS,
            "queryMaxColumns" to TextsLimits.QUERY_MAX_COLUMNS,
            "queryCellMaxCodePoints" to TextsLimits.QUERY_CELL_MAX_CODE_POINTS,
        ), texts.getValue("limits").jsonObject.mapValues { it.value.jsonPrimitive.int })

        val exits = ProtocolFiles.getObject("exit-codes.json")
        val refusals = file.getValue("refusals").jsonObject
        TextsRefusal.entries.forEach { refusal ->
            val name = refusals.getValue(refusal.key).jsonObject.getValue("exit").jsonPrimitive.content
            assertEquals(exits.getValue(name).jsonPrimitive.int, refusal.exit)
            assertEquals(refusal, TextsRefusal.parse(refusal.encode()))
        }
    }

    @Test fun `Texts fields match the pinned calls and event`() {
        val calls = texts.getValue("calls").jsonObject
        val query = TextsRequest.Query("content://sms", listOf("body"), null, emptyList(), 100)
        fun assertFields(call: TextsCall<*, *>, side: String, json: String) {
            val shape = calls.getValue(call.key).jsonObject.getValue(side).jsonObject
            assertEquals(shape.filterValues { !it.jsonPrimitive.content.endsWith("?") }.keys, fields(json))
        }
        assertFields(TextsCall.SEND, "request", TextsCall.SEND.encodeRequest(TextsRequest.Send("123", "Example")))
        assertFields(TextsCall.SEND, "reply", TextsCall.SEND.encodeReply(TextsReply.Empty))
        assertFields(TextsCall.QUERY, "request", TextsCall.QUERY.encodeRequest(query))
        val sorted = TextsRequest.Query("content://sms", listOf("body"), null, emptyList(), 100, "date DESC")
        assertEquals(
            calls.getValue("query").jsonObject.getValue("request").jsonObject.keys,
            fields(TextsCall.QUERY.encodeRequest(sorted)),
        )
        assertEquals("string or null?", calls.getValue("query").jsonObject.getValue("request").jsonObject.getValue("sortOrder").jsonPrimitive.content)
        assertFields(TextsCall.QUERY, "reply", TextsCall.QUERY.encodeReply(TextsReply.Rows(emptyList())))
        assertFields(TextsCall.WATCH, "request", TextsCall.WATCH.encodeRequest(TextsRequest.Empty))
        assertFields(TextsCall.WATCH, "reply", TextsCall.WATCH.encodeReply(TextsReply.Empty))
        val callback = file.getValue("callback").jsonObject
        val event = callback.getValue("events").jsonObject.getValue("text_received").jsonObject
        assertEquals(ModuleProtocol.CALLBACK_DESCRIPTOR, callback.getValue("descriptor").jsonPrimitive.content)
        assertEquals(true, callback.getValue("oneway").jsonPrimitive.boolean)
        assertEquals(TextsEvent.TEXT_RECEIVED.code, event.getValue("code").jsonPrimitive.int)
        assertEquals(event.getValue("fields").jsonObject.keys, fields(TextsEvent.TEXT_RECEIVED.encode(TextsEvent.Received("123", "Example", 0))))
    }

    private fun fields(json: String): Set<String> =
        kotlinx.serialization.json.Json.decodeFromString(JsonObject.serializer(), json).keys
}

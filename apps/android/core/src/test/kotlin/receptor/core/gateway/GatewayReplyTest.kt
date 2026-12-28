package receptor.core.gateway

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class GatewayReplyTest {
    private val id = "0123456789abcdef0123456789abcdef"

    @Test fun `a reply is a head, chunks of bounded size and an end, all carrying the id`() {
        val body = "a".repeat(GatewayReply.MAX_CHUNK_CHARS * 2 + 1)
        val frames = GatewayReply.buildFrames(id, 200, mapOf("content-type" to "application/json"), body).map { ReceptorJson.parseToJsonElement(it).jsonObject }
        assertEquals(listOf("head", "chunk", "chunk", "chunk", "end"), frames.map { it.text("t") })
        assertEquals(setOf(id), frames.map { it.text("id") }.toSet())
        assertEquals("200", frames.first().text("status"))
        assertEquals(body, frames.filter { it.text("t") == "chunk" }.joinToString("") { it.text("data") })
    }

    @Test fun `a chunk boundary never splits a surrogate pair`() {
        val body = "a".repeat(GatewayReply.MAX_CHUNK_CHARS - 1) + "😀" + "b"
        val chunks = GatewayReply.buildFrames(id, 200, emptyMap(), body).map { ReceptorJson.parseToJsonElement(it).jsonObject }
            .filter { it.text("t") == "chunk" }.map { it.text("data") }
        assertEquals(body, chunks.joinToString(""))
        for (chunk in chunks) {
            assertEquals(false, chunk.first().isLowSurrogate(), "chunk starts mid-pair")
            assertEquals(false, chunk.last().isHighSurrogate(), "chunk ends mid-pair")
        }
    }

    @Test fun `an empty reply has a head and an end and no chunk`() {
        val frames = GatewayReply.buildFrames(id, 202, emptyMap(), "").map { ReceptorJson.parseToJsonElement(it).jsonObject.text("t") }
        assertEquals(listOf("head", "end"), frames)
    }

    @Test fun `an end names failure only when the reply failed, and then as the field the protocol file names`() {
        assertEquals(setOf("t", "id"), ReceptorJson.parseToJsonElement(GatewayReply.buildEnd(id)).jsonObject.keys)
        val failed = ReceptorJson.parseToJsonElement(GatewayReply.buildEnd(id, isFailed = true)).jsonObject
        assertEquals(setOf("t", "id", "failed"), failed.keys)
        assertEquals("true", failed.text("failed"))
        assertEquals("failed", GatewayReply.END_FAILED_FIELD)
    }

    @Test fun `a head names no encoding, because the bytes of a body travel as binary frames`() {
        assertEquals(setOf("t", "id", "status", "headers"), ReceptorJson.parseToJsonElement(GatewayReply.buildHead(id, 200, emptyMap())).jsonObject.keys)
    }

    @Test fun `a binary chunk is a reply body frame for the request id that holds its bytes whole`() {
        val bytes = ByteArray(GatewayReply.MAX_BINARY_CHUNK_BYTES) { (it * 31).toByte() }
        val frame = assertNotNull(GatewayBinaryFrame.parse(GatewayReply.buildBinaryChunk(id, bytes)))
        assertEquals(GatewayBinaryFrame.Kind.REPLY_BODY, frame.kind)
        assertEquals(id, frame.id)
        assertEquals(bytes.toList(), frame.payload.toList())
    }

    @Test fun `a binary chunk over the size cap is refused`() {
        assertFailsWith<IllegalArgumentException> { GatewayReply.buildBinaryChunk(id, ByteArray(GatewayReply.MAX_BINARY_CHUNK_BYTES + 1)) }
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
}

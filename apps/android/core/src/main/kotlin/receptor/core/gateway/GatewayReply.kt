package receptor.core.gateway

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson

object GatewayReply {
    const val MAX_CHUNK_CHARS = 256 * 1024
    const val MAX_BINARY_CHUNK_BYTES = 256 * 1024
    const val REPLY_WINDOW_BYTES = 1024L * 1024L
    const val END_FAILED_FIELD = "failed"

    fun buildConnectionEnded(ref: receptor.core.remote.ConnectionRef): String = encode(buildJsonObject {
        put(GatewayFrameType.FIELD, GatewayFrameType.CONNECTION_ENDED.wireName)
        put("ref", ref.value)
    })

    fun buildFrames(id: String, status: Int, headers: Map<String, String>, body: String): List<String> =
        listOf(buildHead(id, status, headers)) + buildChunks(id, body) + buildEnd(id)

    fun buildHead(id: String, status: Int, headers: Map<String, String>): String = encode(buildJsonObject {
        put(GatewayFrameType.FIELD, GatewayFrameType.HEAD.wireName)
        put("id", id)
        put("status", status)
        put("headers", JsonObject(headers.mapValues { JsonPrimitive(it.value) }))
    })

    private fun buildChunks(id: String, data: String): List<String> = splitIntoChunks(data).map { buildChunk(id, it) }

    fun buildBinaryChunk(id: String, bytes: ByteArray): ByteArray {
        require(bytes.size <= MAX_BINARY_CHUNK_BYTES) { "binary chunk too large" }
        return GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REPLY_BODY, id, bytes)
    }

    fun buildEnd(id: String, isFailed: Boolean = false, readUntrusted: Boolean? = null): String = encode(buildJsonObject {
        put(GatewayFrameType.FIELD, GatewayFrameType.END.wireName)
        put("id", id)
        if (isFailed) put(END_FAILED_FIELD, true)
        else readUntrusted?.let { put(DeviceSet.READ_UNTRUSTED, it) }
    })

    fun buildChunk(id: String, data: String): String = encode(buildJsonObject {
        put(GatewayFrameType.FIELD, GatewayFrameType.CHUNK.wireName)
        put("id", id)
        put("data", data)
    })

    fun splitIntoChunks(text: String): List<String> {
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + MAX_CHUNK_CHARS, text.length)
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            chunks += text.substring(start, end)
            start = end
        }
        return chunks
    }

    private fun encode(frame: JsonObject): String = ReceptorJson.encodeToString(JsonObject.serializer(), frame)
}

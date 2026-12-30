package receptor.core.gateway

import receptor.core.files.DeviceTransfer
import receptor.core.findText
import receptor.core.findTrueOrFalse
import receptor.core.findWholeNumber
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.remote.ConnectionRef
import java.net.URLDecoder

sealed interface GatewayInput {
    data object Ignored : GatewayInput
    data object Invalid : GatewayInput

    data class Request(
        val id: String,
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: GatewayBody,
        val call: DeviceSet.Call = DeviceSet.Call.Single,
    ) : GatewayInput {
        fun header(name: String): String? = headers[name.lowercase()]
    }

    data class AwaitsBody(val head: Request, val bodyBytes: Int) : GatewayInput {
        fun complete(body: Body): Request? =
            if (body.id == head.id && body.bytes.size == bodyBytes) head.copy(body = GatewayBody.Binary(body.bytes)) else null
    }

    class Body(val id: String, val bytes: ByteArray) : GatewayInput {
        override fun equals(other: Any?): Boolean = other is Body && id == other.id && bytes.contentEquals(other.bytes)

        override fun hashCode(): Int = 31 * id.hashCode() + bytes.contentHashCode()
    }

    data class Cancel(val id: String) : GatewayInput

    data class Credit(val id: String, val bytes: Long) : GatewayInput

    data class UsageLimit(val limit: GatewayUsageLimit) : GatewayInput

    data class Route(val route: GatewayRoute, val reportsReady: Boolean = false) : GatewayInput

    data class Owner(val isLinked: Boolean, val account: GatewayAccount? = null) : GatewayInput

    data class ConnectionReady(val ref: ConnectionRef) : GatewayInput

    companion object {
        const val MAX_FRAME_BYTES = 8 * 1024 * 1024
        private const val MAX_BODY_BYTES = (MAX_FRAME_BYTES - GatewayBinaryFrame.HEADER_BYTES).toLong()
        val FORWARDED_HEADERS = setOf(
            "authorization", "accept", "content-type", "content-length", "mcp-protocol-version", "mcp-session-id", "mcp-method", "mcp-name",
        )
        const val BODY_BYTES_FIELD = "bodyBytes"
        const val LINKED_FIELD = "linked"
        const val ACCOUNT_FIELD = "account"
        const val ROUTE_READY_FIELD = "connectionReady"
        private val METHODS = setOf("GET", "POST", "PUT")

        fun parse(text: String, recordInputFailure: FailureRecorder): GatewayInput {
            if (countUtf8Bytes(text) > MAX_FRAME_BYTES) {
                recordInputFailure("Gateway frame too large")
                return Invalid
            }
            val input = parseObject(text)?.let(::parseFrame) ?: Invalid
            if (input == Invalid) recordInputFailure("Invalid gateway frame")
            return input
        }

        fun parseBinary(bytes: ByteArray, recordInputFailure: FailureRecorder): GatewayInput {
            if (bytes.size > MAX_FRAME_BYTES) {
                recordInputFailure("Gateway frame too large")
                return Invalid
            }
            val frame = GatewayBinaryFrame.parse(bytes)
            if (frame?.kind != GatewayBinaryFrame.Kind.REQUEST_BODY) {
                recordInputFailure("Invalid gateway frame")
                return Invalid
            }
            return Body(frame.id, frame.payload)
        }

        private fun parseFrame(fields: JsonObject): GatewayInput = when (GatewayFrameType.find(fields.findText(GatewayFrameType.FIELD))) {
            GatewayFrameType.REQUEST -> parseRequest(fields)
            GatewayFrameType.CANCEL -> fields.findId()?.let(::Cancel) ?: Invalid
            GatewayFrameType.CREDIT -> parseCredit(fields)
            GatewayFrameType.LIMIT -> GatewayUsageLimit.parse(fields)?.let(::UsageLimit) ?: Invalid
            GatewayFrameType.ROUTE -> parseRoute(fields)
            GatewayFrameType.OWNER -> parseOwner(fields)
            GatewayFrameType.CONNECTION_READY -> ConnectionRef.find(fields.findText("ref"))?.let(::ConnectionReady) ?: Invalid
            GatewayFrameType.HEAD, GatewayFrameType.CHUNK, GatewayFrameType.END, GatewayFrameType.CONNECTION_ENDED, GatewayFrameType.CONNECTION_AWAITED, null -> Ignored
        }

        private fun parseRequest(fields: JsonObject): GatewayInput {
            val id = fields.findId() ?: return Invalid
            val method = fields.findText("method")?.takeIf { it in METHODS } ?: return Invalid
            val target = fields.findText("path")?.takeIf { it.startsWith("/") && '#' !in it } ?: return Invalid
            val path = target.substringBefore('?')
            val query = parseQuery(target.substringAfter('?', "")) ?: return Invalid
            val text = fields.findText("body") ?: return Invalid
            val headers = fields["headers"] as? JsonObject ?: return Invalid
            val forwarded = mutableMapOf<String, String>()
            for ((name, value) in headers) {
                val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return Invalid
                val key = name.lowercase()
                if (key in DeviceSet.headers && key in forwarded) return Invalid
                if (key in FORWARDED_HEADERS || key in DeviceSet.headers) forwarded[key] = text
            }
            val support = forwarded[DeviceSet.SUPPORT]
            if (support != null && support != DeviceSet.VERSION) return Invalid
            val source = forwarded[DeviceSet.READ_ON]
            val proof = forwarded[DeviceTransfer.PROOF]?.let { DeviceTransfer.Proof.find(it) ?: return Invalid }
            val call = when {
                (source != null || proof != null) && support == null -> return Invalid
                support == null -> DeviceSet.Call.Single
                else -> DeviceSet.Call.Member(source?.let { DeviceSet.Handle.find(it) ?: return Invalid }, proof)
            }
            val bodyBytes = fields[BODY_BYTES_FIELD] ?: return Request(id, method, path, query, forwarded, GatewayBody.Text(text), call)
            if (text.isNotEmpty()) return Invalid
            val count = (bodyBytes as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 1..MAX_BODY_BYTES } ?: return Invalid
            return AwaitsBody(Request(id, method, path, query, forwarded, GatewayBody.Text(""), call), count.toInt())
        }

        private fun parseRoute(fields: JsonObject): GatewayInput {
            val route = fields.findText("prefix")?.let(GatewayRoute::parse) ?: return Invalid
            return Route(route, reportsReady = fields.findTrueOrFalse(ROUTE_READY_FIELD) == true)
        }

        private fun parseOwner(fields: JsonObject): GatewayInput {
            val isLinked = fields.findTrueOrFalse(LINKED_FIELD) ?: return Invalid
            return Owner(isLinked, GatewayAccount.parse(fields.findText(ACCOUNT_FIELD)).takeIf { isLinked })
        }

        private fun parseCredit(fields: JsonObject): GatewayInput {
            val id = fields.findId() ?: return Invalid
            val bytes = fields.findWholeNumber("bytes")?.takeIf { it in 1..GatewayReply.REPLY_WINDOW_BYTES } ?: return Invalid
            return Credit(id, bytes)
        }

        private fun parseQuery(text: String): Map<String, String>? {
            val query = mutableMapOf<String, String>()
            for (pair in text.split('&').filter { it.isNotEmpty() }) {
                val name = decodeOrNull(pair.substringBefore('=')) ?: return null
                val value = decodeOrNull(pair.substringAfter('=', "")) ?: return null
                query.putIfAbsent(name, value)
            }
            return query
        }

        private fun decodeOrNull(text: String): String? =
            runCatching { URLDecoder.decode(text, Charsets.UTF_8) }.getOrNull()

        private fun parseObject(text: String): JsonObject? =
            runCatching { ReceptorJson.parseToJsonElement(text) as? JsonObject }.getOrNull()

        private fun JsonObject.findId(): String? = findText("id")?.takeIf(GatewayRequestId::isWellFormed)
    }
}

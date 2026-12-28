package receptor.core.wire

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

object WaitingReply {
    fun toWire(waitingFor: String?): JsonElement = waitingFor?.let(::JsonPrimitive) ?: JsonNull

    fun parse(reply: JsonElement): String? = (reply as? JsonPrimitive)?.takeIf { it.isString }?.content
}

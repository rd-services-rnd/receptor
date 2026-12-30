package receptor.core.wire

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.gateway.GatewayFrameType
import receptor.core.remote.ConnectionRef

enum class ConnectionReport(type: GatewayFrameType) {
    ENDED(GatewayFrameType.CONNECTION_ENDED),
    READY(GatewayFrameType.CONNECTION_READY),
    ;

    val key = type.wireName

    fun build(refs: Set<ConnectionRef>) = JsonArray(refs.map { JsonPrimitive(it.value) })

    fun parse(message: JsonObject): Set<ConnectionRef> = find(message).orEmpty()

    fun find(message: JsonObject): Set<ConnectionRef>? {
        val values = message[key] ?: return null
        require(values is JsonArray)
        return values.mapTo(mutableSetOf()) {
            require(it is JsonPrimitive && it.isString)
            ConnectionRef.parse(it.content)
        }
    }
}

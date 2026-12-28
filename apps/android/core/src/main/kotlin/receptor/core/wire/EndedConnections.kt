package receptor.core.wire

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.gateway.GatewayFrameType
import receptor.core.remote.ConnectionRef

object EndedConnections {
    val key = GatewayFrameType.CONNECTION_ENDED.wireName

    fun build(refs: Set<ConnectionRef>) = JsonArray(refs.map { JsonPrimitive(it.value) })

    fun parse(message: JsonObject): Set<ConnectionRef> {
        val values = message[key] ?: return emptySet()
        require(values is JsonArray)
        return values.mapTo(mutableSetOf()) {
            require(it is JsonPrimitive && it.isString)
            ConnectionRef.parse(it.content)
        }
    }
}

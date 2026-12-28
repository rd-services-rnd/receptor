package receptor.core.wire

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.files.FrontHome

object FrontHomesReply {
    const val CONNECTIONS = "front_home_connections"

    fun build(connectionIds: Iterable<String>) = JsonArray(connectionIds.map(::JsonPrimitive))

    fun parse(reply: JsonElement): Set<FrontHome>? {
        val connections = (reply as? JsonObject)?.get(CONNECTIONS) ?: return null
        require(connections is JsonArray)
        return connections.mapTo(mutableSetOf()) {
            require(it is JsonPrimitive && it.isString)
            FrontHome.parse(it.content)
        }
    }
}

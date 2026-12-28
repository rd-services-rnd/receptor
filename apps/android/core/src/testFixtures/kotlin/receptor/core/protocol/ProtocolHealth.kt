package receptor.core.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object ProtocolHealth {
    private fun getFile(): JsonObject = ProtocolFiles.getObject("health.json")

    fun getRoute(): Pair<String, String> {
        val route = getFile().getValue("route").jsonObject
        return route.getValue("method").jsonPrimitive.content to route.getValue("path").jsonPrimitive.content
    }

    fun listTexts(name: String): List<String> = ProtocolRelay.listTexts(getFile().getValue(name))

    fun getInt(name: String): Int = getFile().getValue(name).jsonPrimitive.int
}

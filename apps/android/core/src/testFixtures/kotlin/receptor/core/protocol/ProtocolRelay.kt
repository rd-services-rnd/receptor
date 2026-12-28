package receptor.core.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object ProtocolRelay {
    fun getSection(name: String): JsonObject = ProtocolFiles.getObject("relay.json").getValue(name).jsonObject

    fun listTexts(values: JsonElement): List<String> = values.jsonArray.map { it.jsonPrimitive.content }

    fun listCalls(calls: JsonElement): Set<Pair<String, String>> = calls.jsonArray.map {
        val call = it.jsonObject
        call.getValue("method").jsonPrimitive.content to call.getValue("path").jsonPrimitive.content
    }.toSet()
}

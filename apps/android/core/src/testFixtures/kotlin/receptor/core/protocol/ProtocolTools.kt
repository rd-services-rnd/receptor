package receptor.core.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.wire.ExecMode

object ProtocolTools {
    private const val MODES = "modes"
    private const val NAME = "name"

    private fun getToolsObject() = ProtocolFiles.getObject("mcp-tools.json")

    fun getName(tool: JsonObject): String = tool.getValue(NAME).jsonPrimitive.content

    fun list(): List<JsonObject> = getToolsObject().getValue("tools").jsonArray.map { it.jsonObject }

    fun buildForMode(tool: JsonObject, mode: ExecMode): JsonObject {
        val modes = tool[MODES]?.jsonObject ?: return tool
        require(modes.keys == ExecMode.entries.map { it.key }.toSet()) { "The modes of ${getName(tool)} are ${modes.keys}, not every exec mode" }
        val shared = tool - MODES
        val forMode = modes.getValue(mode.key).jsonObject
        require(shared.keys.intersect(forMode.keys).isEmpty()) { "${getName(tool)} states ${shared.keys.intersect(forMode.keys)} both at the top and in ${mode.key}" }
        return JsonObject(shared + forMode)
    }
}

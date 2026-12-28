package receptor.core.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class ToolDef(
    val name: String,
    val title: String,
    val description: String,
    val inputSchema: JsonObject,
    val annotations: JsonObject? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("name", name)
        put("title", title)
        put("description", description)
        put("inputSchema", inputSchema)
        annotations?.let { put("annotations", it) }
    }
}

data class ToolResult(
    val content: List<JsonObject>,
    val structured: JsonElement? = null,
    val isError: Boolean = false,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("content", JsonArray(content))
        structured?.let { put("structuredContent", it) }
        put("isError", isError)
    }

    companion object {
        fun text(text: String, structured: JsonElement? = null, isError: Boolean = false) =
            ToolResult(listOf(textContent(text)), structured, isError)

        fun textContent(text: String) = buildJsonObject {
            put("type", "text")
            put("text", text)
        }

        fun imageContent(base64: String, mimeType: String) = buildJsonObject {
            put("type", "image")
            put("data", base64)
            put("mimeType", mimeType)
        }
    }
}

class ToolContext(
    val principal: Principal,
    val clientName: String?,
    val progress: suspend (message: String) -> Unit,
)

interface ToolHost {
    fun tools(principal: Principal): List<ToolDef>

    suspend fun call(name: String, arguments: JsonObject, context: ToolContext): ToolResult
}

class ToolInputException(message: String) : Exception(message)

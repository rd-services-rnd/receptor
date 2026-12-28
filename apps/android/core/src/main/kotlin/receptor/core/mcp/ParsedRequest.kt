package receptor.core.mcp

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

class ParsedRequest(
    val id: JsonElement?,
    val method: String,
    val operation: RequestOperation,
    val version: String,
    val modern: Boolean,
) {
    val isNotification get() = id == null
}

data class McpReply(val status: Int, val body: JsonObject?)

sealed class Parsed {
    class Ok(val request: ParsedRequest) : Parsed()
    class Fail(val reply: McpReply) : Parsed()
}

package receptor.core.mcp

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

sealed interface RequestOperation {
    class Initialize(val version: String) : RequestOperation
    data object Discover : RequestOperation
    data object Ping : RequestOperation
    data object ListTools : RequestOperation
    data object ListSkills : RequestOperation
    class Lookup(val uri: String?, val read: Boolean) : RequestOperation
    data object ListResources : RequestOperation
    data object ListPrompts : RequestOperation
    data object Unknown : RequestOperation
    data object MissingToolName : RequestOperation
    class CallTool(
        val name: String,
        val arguments: JsonObject,
        val progressToken: JsonElement?,
        val clientName: String?,
    ) : RequestOperation
}

fun parseRequestOperation(method: String, params: JsonObject, recordInputFailure: (String) -> Unit): RequestOperation = when (method) {
    "initialize" -> {
        val asked = (params["protocolVersion"] as? JsonPrimitive)?.contentOrNull
        RequestOperation.Initialize(if (asked in Protocol.INITIALIZE_VERSIONS) asked!! else Protocol.INITIALIZE_VERSIONS.first())
    }
    "server/discover" -> RequestOperation.Discover
    "ping" -> RequestOperation.Ping
    "tools/list" -> RequestOperation.ListTools
    "skills/list" -> RequestOperation.ListSkills
    "skills/get", "resources/read" -> RequestOperation.Lookup(
        (params["uri"] as? JsonPrimitive)?.takeIf { it.isString }?.content, method == "resources/read",
    )
    "resources/list" -> RequestOperation.ListResources
    "prompts/list" -> RequestOperation.ListPrompts
    "tools/call" -> {
        val name = (params["name"] as? JsonPrimitive)?.contentOrNull
        if (name == null) RequestOperation.MissingToolName else RequestOperation.CallTool(
            name,
            params["arguments"] as? JsonObject ?: JsonObject(emptyMap()),
            (params["_meta"] as? JsonObject)?.get("progressToken"),
            parseClientName(params, recordInputFailure),
        )
    }
    else -> RequestOperation.Unknown
}

private fun parseClientName(params: JsonObject, recordInputFailure: (String) -> Unit): String? {
    fun name(info: JsonElement?): String? {
        val value = (info as? JsonObject)?.get("name") ?: return null
        if (value == JsonNull) return null
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (text == null) recordInputFailure("Invalid MCP client metadata")
        return text
    }
    return name((params["_meta"] as? JsonObject)?.get(Protocol.META_CLIENT_INFO)) ?: name(params["clientInfo"])
}

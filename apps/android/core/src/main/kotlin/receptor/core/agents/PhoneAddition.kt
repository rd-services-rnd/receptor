package receptor.core.agents

import java.net.URI
import java.net.URLDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.findText
import receptor.core.findWholeNumber

data class PhoneAddition(val agentName: String, val replaces: ConnectedPhone? = null) {
    val signedText: String get() = if (replaces == null) "add this phone" else "replace ${replaces.device}"
}

class AdditionTicket private constructor(val ticket: String, val authorizeParams: Map<String, String>, val expiresAtMs: Long) {
    val base: String get() = authorizeParams.getValue(RESOURCE).removeSuffix(MCP_PATH)

    companion object {
        private const val RESOURCE = "resource"
        private const val MCP_PATH = "/mcp"
        private val NEEDED = setOf("client_id", "redirect_uri", "response_type", "code_challenge_method", "code_challenge", "state", RESOURCE)
        private val KNOWN = NEEDED + "scope"

        fun parse(fields: JsonObject, expectedBase: String): AdditionTicket? {
            val ticket = fields.findText("ticket")?.takeIf { it.isNotEmpty() } ?: return null
            val params = fields.findText("authorizeQuery")?.let(::parseQuery) ?: return null
            val expiresAtMs = fields.findWholeNumber("expiresAtMs") ?: return null
            if (!params.keys.containsAll(NEEDED) || !KNOWN.containsAll(params.keys)) return null
            if (params[RESOURCE] != expectedBase + MCP_PATH) return null
            return AdditionTicket(ticket, params, expiresAtMs)
        }

        private fun parseQuery(query: String): Map<String, String>? {
            val pairs = query.split('&').map { pair ->
                val key = pair.substringBefore('=', "").ifEmpty { return null }
                key to runCatching { URLDecoder.decode(pair.substringAfter('='), Charsets.UTF_8) }.getOrElse { return null }
            }
            return pairs.toMap().takeIf { it.size == pairs.size }
        }
    }
}

object AgentPhonesCalls {
    const val LIST_PATH = "/v1/phone/agents"
    const val JOINS_AGENTS = "joinsAgents"

    fun toStartPath(agentId: String) = "$LIST_PATH/$agentId/addition"

    fun toFinishPath(agentId: String) = "${toStartPath(agentId)}/finish"

    fun buildStart(replaces: String?): JsonObject = buildJsonObject { replaces?.let { put("replaces", it) } }

    fun buildFinish(ticket: String, location: String): JsonObject = buildJsonObject {
        put("ticket", ticket)
        put("location", location)
    }

    fun parseFinish(fields: JsonObject): String? = fields.findText("device")?.takeIf { it.isNotBlank() }

    fun isApproved(location: String): Boolean =
        runCatching { URI(location).rawQuery }.getOrNull().orEmpty().split('&').any { it.startsWith("code=") }
}

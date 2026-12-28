package receptor.server.hosted

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.catchAndRecordFailure
import receptor.core.findText
import receptor.core.remote.RemoteNarrowing

internal enum class RelayPhoneCommand(val wireName: String) {
    APPROVE("approve"),
    DECLINE("decline"),
    HOLD("hold"),
    CONNECTIONS("connections"),
    OFFLINE("offline"),
    ONLINE("online"),
    QUIT("quit"),
    ;

    companion object {
        private const val FIELD = "do"

        fun find(line: String, recordFailure: FailureRecorder): RelayPhoneCommand? {
            val fields = recordFailure.catchAndRecordFailure("Relay phone command unreadable") {
                ReceptorJson.parseToJsonElement(line) as JsonObject
            }.getOrNull() ?: return null
            val name = fields.findText(FIELD)
            return entries.firstOrNull { it.wireName == name } ?: null.also { recordFailure("Relay phone command unknown") }
        }
    }
}

internal sealed interface RelayPhoneEvent {
    data object Online : RelayPhoneEvent
    data object Offline : RelayPhoneEvent
    data object Removed : RelayPhoneEvent
    data class Owner(val isLinked: Boolean) : RelayPhoneEvent
    data class Request(val client: String, val matchNumber: String) : RelayPhoneEvent
    data class Narrowed(val narrowing: RemoteNarrowing) : RelayPhoneEvent
    data class Connections(val refs: List<String>) : RelayPhoneEvent

    fun toLine(): String = when (this) {
        Online -> buildLine("online")
        Offline -> buildLine("offline")
        Removed -> buildLine("removed")
        is Owner -> buildLine("owner", "linked" to JsonPrimitive(isLinked))
        is Request -> buildLine("request", "client" to JsonPrimitive(client), "matchNumber" to JsonPrimitive(matchNumber))
        is Narrowed -> buildLine("narrowed", "kind" to JsonPrimitive(narrowing.kind.wireName), "ref" to JsonPrimitive(narrowing.toRefText()))
        is Connections -> buildLine("connections", "refs" to JsonArray(refs.map(::JsonPrimitive)))
    }

    private fun buildLine(event: String, vararg fields: Pair<String, JsonElement>): String =
        JsonObject(mapOf("event" to JsonPrimitive(event)) + fields).toString()
}

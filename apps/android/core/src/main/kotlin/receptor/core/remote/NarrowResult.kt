package receptor.core.remote

import receptor.core.findText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class NarrowResult(val wireName: String) {
    APPLIED("applied"),
    REFUSED("refused"),
    ;

    fun toWire(): JsonObject = JsonObject(mapOf(RESULT to JsonPrimitive(wireName)))

    companion object {
        const val RESULT = "result"

        fun parseWire(fields: JsonObject): NarrowResult =
            requireNotNull(entries.firstOrNull { it.wireName == fields.findText(RESULT) }) { "Unknown narrow result" }
    }
}

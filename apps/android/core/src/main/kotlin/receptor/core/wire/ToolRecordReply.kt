package receptor.core.wire

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.findText
import receptor.core.policy.Policy

sealed interface ToolRecordReply {
    fun toWire(): JsonElement

    data object Recorded : ToolRecordReply {
        override fun toWire(): JsonElement = JsonPrimitive(true)
    }

    data class Refused(val text: String) : ToolRecordReply {
        override fun toWire(): JsonElement = buildJsonObject { put(REFUSAL, text) }
    }

    companion object {
        const val REFUSAL = "refusal"
        private const val ANSWER_SLACK_MS = 30_000L
        const val WAIT_MS = Policy.ASK_TIMEOUT_MS + ANSWER_SLACK_MS

        fun parse(reply: JsonElement): ToolRecordReply? {
            if (reply == Recorded.toWire()) return Recorded
            val text = (reply as? JsonObject)?.findText(REFUSAL) ?: return null
            return Refused(text)
        }
    }
}

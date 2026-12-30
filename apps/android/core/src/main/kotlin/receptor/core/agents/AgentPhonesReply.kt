package receptor.core.agents

import kotlinx.serialization.json.JsonObject
import receptor.core.ReceptorJson
import receptor.core.findText

sealed interface AgentPhonesReply<out T> {
    data class Answered<T>(val value: T) : AgentPhonesReply<T>
    data class Refused(val reason: AgentPhonesRefusal) : AgentPhonesReply<Nothing>
    data object Unsupported : AgentPhonesReply<Nothing>
    data object Unclear : AgentPhonesReply<Nothing>

    companion object {
        const val UNSUPPORTED_STATUS = 404
        private const val HTTP_OK = 200

        fun <T> parse(status: Int, body: String, parseValue: (JsonObject) -> T?): AgentPhonesReply<T> {
            val fields = runCatching { ReceptorJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
            val refusal = fields?.findText(AgentPhonesRefusal.FIELD)
            return when {
                refusal != null -> AgentPhonesRefusal.find(refusal)?.let(::Refused) ?: if (status == UNSUPPORTED_STATUS) Unsupported else Unclear
                status == UNSUPPORTED_STATUS -> Unsupported
                status == HTTP_OK -> fields?.let(parseValue)?.let { Answered(it) } ?: Unclear
                else -> Unclear
            }
        }
    }
}

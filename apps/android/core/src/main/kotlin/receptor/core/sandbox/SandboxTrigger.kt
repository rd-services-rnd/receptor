package receptor.core.sandbox

import kotlinx.serialization.Serializable

@Serializable
data class SandboxTrigger(val name: String, val event: String) {
    fun toVariables(): Map<String, String> = mapOf(NAME to name, EVENT to event)

    fun requireWithinLimit() = require(event.length <= MAX_EVENT_CHARS) { "a trigger's event is too long" }

    companion object {
        const val NAME = "RECEPTOR_TRIGGER"
        const val EVENT = "RECEPTOR_EVENT"
        const val MAX_EVENT_CHARS = 100_000
    }
}

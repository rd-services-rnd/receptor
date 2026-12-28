package receptor.core.modules.texts

import kotlinx.serialization.Serializable
import receptor.core.modules.ModuleEvent
import receptor.core.modules.hasAtMostCodePoints

object TextsEvent {
    @Serializable
    class Received(val from: String, val body: String, val receivedMs: Long) {
        init {
            require(from.isNotEmpty() && from.hasAtMostCodePoints(TextsLimits.ADDRESS_MAX_CODE_POINTS))
            require(body.hasAtMostCodePoints(TextsLimits.BODY_MAX_CODE_POINTS))
            require(receivedMs >= 0)
        }
    }

    val TEXT_RECEIVED = ModuleEvent(2, Received.serializer(), strict = true)
}

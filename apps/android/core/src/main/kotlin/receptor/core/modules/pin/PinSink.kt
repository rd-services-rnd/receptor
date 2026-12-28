package receptor.core.modules.pin

import kotlinx.serialization.Serializable
import receptor.core.modules.ModuleMessageJson
import receptor.core.modules.ModuleProtocol
import receptor.core.screen.SavedPin

object PinSink {
    const val DESCRIPTOR = "app.receptor.IPinSink"
    const val TYPE = 1

    fun encode(pin: SavedPin): String =
        ModuleMessageJson.encode(Digits.serializer(), Digits(pin), ModuleProtocol.REQUEST_MAX_BYTES)

    fun parse(json: String): SavedPin =
        ModuleMessageJson.parse(Digits.serializer(), json, ModuleProtocol.REQUEST_MAX_BYTES, strict = true).pin

    @Serializable
    private class Digits(@Serializable(with = SavedPin.Serializer::class) val pin: SavedPin)
}

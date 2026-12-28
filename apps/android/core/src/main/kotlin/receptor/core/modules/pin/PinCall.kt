package receptor.core.modules.pin

import kotlinx.serialization.KSerializer
import receptor.core.modules.ModuleAbility.Tier
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.ModuleMessageJson

class PinCall<Q : PinRequest, A : PinReply> private constructor(
    val key: String,
    val code: Int,
    val tier: Tier,
    private val request: KSerializer<Q>,
    private val reply: KSerializer<A>,
) {
    val targetInterface get() = Standard.SCREEN_PIN

    fun parseRequest(json: String): Q = ModuleMessageJson.parse(request, json, ModuleProtocol.REQUEST_MAX_BYTES)
    fun encodeRequest(value: Q): String = ModuleMessageJson.encode(request, value, ModuleProtocol.REQUEST_MAX_BYTES)
    fun parseReply(json: String): A = ModuleMessageJson.parse(reply, json, ModuleProtocol.REPLY_MAX_BYTES)
    fun encodeReply(value: A): String = ModuleMessageJson.encode(reply, value, ModuleProtocol.REPLY_MAX_BYTES)

    companion object {
        val FIND_PIN_PLACE = PinCall("find_pin_place", 1, Tier.ACT, PinRequest.FindPlace.serializer(), PinReply.Place.serializer())
        val FORGET_PIN = PinCall("forget_pin", 4, Tier.ACT, PinRequest.Forget.serializer(), PinReply.Empty.serializer())

        val LIST_PINS = PinCall("list_pins", 5, Tier.READ, PinRequest.ListPins.serializer(), PinReply.Listed.serializer())

        val TYPE_PIN = PinCall("type_pin", 6, Tier.ACT, PinRequest.Release.serializer(), PinReply.Empty.serializer())

        val entries = listOf(FIND_PIN_PLACE, FORGET_PIN, LIST_PINS, TYPE_PIN)
    }
}

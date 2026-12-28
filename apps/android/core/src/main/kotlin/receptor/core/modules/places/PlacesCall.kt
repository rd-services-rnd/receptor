package receptor.core.modules.places

import kotlinx.serialization.Serializable
import receptor.core.modules.ModuleAbility.Tier
import receptor.core.modules.ModuleCall
import receptor.core.modules.ModuleEvent
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleMessageJson
import receptor.core.modules.ModuleProtocol

@Serializable
data object PlacesReply

object PlacesCall : ModuleCall<PlacesRequest, PlacesReply> {
    override val code = 1
    override val tier = Tier.ACT
    override val targetInterface = Standard.PLACES
    override val callback = ModuleEvent(4, PlacesUpdate.serializer(), strict = true)

    override fun timeoutMs(args: PlacesRequest) = ModuleProtocol.CALL_TIMEOUT_MS

    fun parseRequest(json: String) =
        ModuleMessageJson.parse(PlacesRequest.serializer(), json, ModuleProtocol.REQUEST_MAX_BYTES, strict = true)

    override fun encodeRequest(value: PlacesRequest) =
        ModuleMessageJson.encode(PlacesRequest.serializer(), value, ModuleProtocol.REQUEST_MAX_BYTES)

    fun encodeReply() = ModuleMessageJson.encode(PlacesReply.serializer(), PlacesReply, ModuleProtocol.REPLY_MAX_BYTES)

    override fun parseReply(json: String, args: PlacesRequest) =
        ModuleMessageJson.parse(PlacesReply.serializer(), json, ModuleProtocol.REPLY_MAX_BYTES, strict = true)
}

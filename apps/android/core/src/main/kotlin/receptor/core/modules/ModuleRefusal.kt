package receptor.core.modules

import kotlinx.serialization.Serializable

@Serializable
internal class ModuleRefusal(val reason: String) {
    fun encode(): String = ModuleMessageJson.encode(serializer(), this, ModuleProtocol.REPLY_MAX_BYTES)

    companion object {
        fun parse(json: String): String = ModuleMessageJson.parse(serializer(), json, ModuleProtocol.REPLY_MAX_BYTES).reason
    }
}

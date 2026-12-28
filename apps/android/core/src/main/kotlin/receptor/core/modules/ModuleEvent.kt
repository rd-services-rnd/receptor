package receptor.core.modules

import kotlinx.serialization.KSerializer

class ModuleEvent<A>(val code: Int, private val serializer: KSerializer<A>, private val strict: Boolean = false) {
    fun parse(json: String): A = ModuleMessageJson.parse(serializer, json, ModuleProtocol.EVENT_MAX_BYTES, strict)
    fun encode(value: A): String = ModuleMessageJson.encode(serializer, value, ModuleProtocol.EVENT_MAX_BYTES)
}

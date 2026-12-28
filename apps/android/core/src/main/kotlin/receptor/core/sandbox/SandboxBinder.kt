package receptor.core.sandbox

import kotlinx.serialization.KSerializer
import receptor.core.ReceptorJson

object SandboxBinder {
    const val DESCRIPTOR = "app.receptor.ISandbox"
    const val MODULE_SERVICE = "app.receptor.sandbox.SandboxModuleService"
    const val ACCEPTED = 1
    const val FILE_ALREADY_EXISTS = 2
    const val REFUSED = 0
    const val NO_ARGUMENTS = "{}"

    fun isFileCollision(call: SandboxCall, code: Int): Boolean = call == SandboxCall.WRITE_FILE && code == FILE_ALREADY_EXISTS

    fun <T> encode(serializer: KSerializer<T>, value: T): String = ReceptorJson.encodeToString(serializer, value)

    fun <T> parse(serializer: KSerializer<T>, json: String): T = ReceptorJson.decodeFromString(serializer, json)
}

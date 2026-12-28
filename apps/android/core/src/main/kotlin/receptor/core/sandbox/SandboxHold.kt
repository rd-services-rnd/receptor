package receptor.core.sandbox

import kotlinx.serialization.Serializable

@Serializable
data class SandboxHold(val held: Boolean) {
    fun toJson(): String = SandboxBinder.encode(serializer(), this)

    companion object {
        fun parse(line: String): SandboxHold = SandboxBinder.parse(serializer(), line)
    }
}

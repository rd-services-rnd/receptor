package receptor.core.sandbox

import kotlinx.serialization.Serializable

@Serializable
data class SandboxWriteFile(val path: String) {
    fun toJson(): String = SandboxBinder.encode(serializer(), this)

    companion object {
        fun parse(json: String): SandboxWriteFile {
            val request = SandboxBinder.parse(serializer(), json)
            require(request.path.startsWith("/")) { "a file to write needs an absolute path" }
            return request
        }
    }
}

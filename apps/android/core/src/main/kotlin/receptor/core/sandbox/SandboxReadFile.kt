package receptor.core.sandbox

import kotlinx.serialization.Serializable

@Serializable
data class SandboxReadFile(val path: String) {
    fun toJson(): String = SandboxBinder.encode(serializer(), this)

    companion object {
        fun parse(json: String): SandboxReadFile {
            val request = SandboxBinder.parse(serializer(), json)
            require(request.path.startsWith("/")) { "a file to read needs an absolute path" }
            return request
        }
    }
}

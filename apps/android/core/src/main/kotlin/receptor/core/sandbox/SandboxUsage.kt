package receptor.core.sandbox

import kotlinx.serialization.Serializable

@Serializable
data class SandboxUsage(val totalBytes: Long, val runningJobs: Int, val fileCount: Long) {
    fun toJson(): String = SandboxBinder.encode(serializer(), this)

    companion object {
        fun parse(json: String): SandboxUsage = SandboxBinder.parse(serializer(), json)
    }
}

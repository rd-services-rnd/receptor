package receptor.core.sandbox

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface SandboxRunFrame {
    @Serializable @SerialName("tick")
    data class Tick(val elapsedMs: Long) : SandboxRunFrame

    @Serializable @SerialName("job")
    data class JobStarted(val jobId: String, val logPath: String) : SandboxRunFrame

    @Serializable @SerialName("job_ended")
    data object JobEnded : SandboxRunFrame

    @Serializable @SerialName("result")
    data class Finished(
        val exitCode: Int,
        val output: String,
        val truncated: Boolean,
        val outputPath: String? = null,
        val durationMs: Long,
        val timedOut: Boolean,
    ) : SandboxRunFrame

    companion object {
        fun encode(frame: SandboxRunFrame): String = SandboxBinder.encode(serializer(), frame)

        fun parse(line: String): SandboxRunFrame = SandboxBinder.parse(serializer(), line)
    }
}

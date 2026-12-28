package receptor.core.sandbox

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson

@Serializable
data class CodeRunRequest(
    val cmd: String,
    val cwd: String? = null,
    val timeoutMs: Long,
    val background: Boolean = false,
    val trigger: SandboxTrigger? = null,
    val usesEgressProxy: Boolean = false,
) {
    fun toJson(): String = SandboxBinder.encode(serializer(), this)

    fun toLaunch() = SandboxLaunch(cmd, cwd, timeoutMs, background, trigger?.toVariables().orEmpty(), usesEgressProxy)

    companion object {
        const val CALL_GRANT_FIELD = "call"

        fun parse(json: String): CodeRunRequest {
            SandboxCallRules.requireRequestFits(json)
            val fields = ReceptorJson.parseToJsonElement(json).jsonObject
            require(CALL_GRANT_FIELD !in fields) { "a Code run carries no call grant" }
            val request = SandboxBinder.parse(serializer(), json)
            SandboxLaunch.requireRunnable(request.cmd, request.timeoutMs)
            request.trigger?.requireWithinLimit()
            return request
        }
    }
}

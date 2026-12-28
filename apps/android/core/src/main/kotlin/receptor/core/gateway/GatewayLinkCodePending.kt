package receptor.core.gateway

data class GatewayLinkCodePending(val requestId: Long, val startedAtMs: Long, val runtimeInstance: String?) {
    fun isTimedOut(nowMs: Long, timeoutMs: Long = TIMEOUT_MS): Boolean = nowMs - startedAtMs >= timeoutMs

    fun shouldFailOnHeartbeat(reportedInstance: String?, startError: String?, nowMs: Long): Boolean =
        startError != null || hasRuntimeRestarted(reportedInstance) || isTimedOut(nowMs)

    fun hasRuntimeRestarted(reportedInstance: String?): Boolean =
        runtimeInstance != null && reportedInstance != null && reportedInstance != runtimeInstance

    companion object {
        const val TIMEOUT_MS = 30_000L
    }
}

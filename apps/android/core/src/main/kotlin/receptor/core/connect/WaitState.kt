package receptor.core.connect

import receptor.core.gateway.GatewayProgress

enum class WaitState {
    LISTENING,
    STARTING,
    PAUSED,
    STOPPED,
    ;

    companion object {
        fun decide(isPaused: Boolean, isRunning: Boolean, isStartFailed: Boolean, isSilent: Boolean, waitedMs: Long): WaitState = when {
            isPaused -> PAUSED
            isStartFailed || isSilent -> STOPPED
            isRunning -> LISTENING
            waitedMs >= GatewayProgress.SHELL_WAIT_GRACE_MS -> STOPPED
            else -> STARTING
        }
    }
}

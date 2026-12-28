package receptor.core.gateway

import receptor.core.connection.HostedKind
import receptor.core.wire.RuntimeHeartbeat

sealed interface GatewayProgress {
    data object Hidden : GatewayProgress
    data object Ready : GatewayProgress
    data object NotLinked : GatewayProgress
    data class Failed(val error: String?) : GatewayProgress
    data object GivingUp : GatewayProgress
    data object GettingAddress : GatewayProgress
    data object Off : GatewayProgress
    data object GivenUp : GatewayProgress
    data object Paused : GatewayProgress
    data object ShellStartFailed : GatewayProgress
    data object ShellStopped : GatewayProgress

    companion object {
        const val SHELL_WAIT_GRACE_MS = 10_000L

        fun isShellStopped(
            heardAgoMs: Long?,
            waitedMs: Long,
            isReportStartFailed: Boolean,
            waitGraceMs: Long = SHELL_WAIT_GRACE_MS,
        ): Boolean = isReportStartFailed ||
            (waitedMs >= waitGraceMs && (heardAgoMs == null || heardAgoMs >= waitGraceMs))

        fun decide(
            hostedKind: HostedKind,
            hostedState: String,
            hostedError: String?,
            signIn: GatewaySignIn,
            isGivingUp: Boolean,
            isPaused: Boolean,
            isShellStartFailed: Boolean,
            isShellStopped: Boolean,
        ): GatewayProgress {
            if (hostedKind !is HostedKind.Gateway) return Hidden
            return when {
                isShellStartFailed -> ShellStartFailed
                isGivingUp -> when {
                    isPaused -> Paused
                    isShellStopped -> ShellStopped
                    else -> GivingUp
                }
                hostedState == RuntimeHeartbeat.HOSTED_ASLEEP -> Ready
                hostedState == RuntimeHeartbeat.HOSTED_NOT_LINKED -> NotLinked
                hostedState == RuntimeHeartbeat.HOSTED_FAILED -> Failed(hostedError)
                isPaused -> Paused
                isShellStopped -> ShellStopped
                hostedState == RuntimeHeartbeat.HOSTED_GIVEN_UP -> GivenUp
                hostedState == RuntimeHeartbeat.HOSTED_OFF && signIn !is GatewaySignIn.Granted -> Off
                else -> GettingAddress
            }
        }
    }
}

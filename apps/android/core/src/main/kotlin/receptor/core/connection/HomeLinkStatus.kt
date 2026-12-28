package receptor.core.connection

import receptor.core.wire.RuntimeHeartbeat

sealed interface HostedLinkFailure {
    data object None : HostedLinkFailure
    data class Failed(val reason: String?) : HostedLinkFailure
}

data class HostedLinkSnapshot(val connectingSinceMs: Long?, val lastFailure: HostedLinkFailure)

class HostedLinkTracker {
    private var connectingSinceMs: Long? = null
    private var lastFailure: HostedLinkFailure = HostedLinkFailure.None

    @Synchronized
    fun onReport(hostedState: String, hostedError: String?, nowMs: Long) {
        when (hostedState) {
            RuntimeHeartbeat.HOSTED_FAILED -> {
                connectingSinceMs = null
                lastFailure = HostedLinkFailure.Failed(findReason(hostedError, lastFailure))
            }
            RuntimeHeartbeat.HOSTED_CONNECTING -> {
                if (connectingSinceMs == null) connectingSinceMs = nowMs
            }
            else -> {
                connectingSinceMs = null
                lastFailure = HostedLinkFailure.None
            }
        }
    }

    @Synchronized
    fun reset() {
        connectingSinceMs = null
        lastFailure = HostedLinkFailure.None
    }

    @Synchronized
    fun snapshot(): HostedLinkSnapshot = HostedLinkSnapshot(connectingSinceMs, lastFailure)
}

private fun findReason(hostedError: String?, lastFailure: HostedLinkFailure): String? =
    hostedError?.takeIf { it.isNotBlank() } ?: (lastFailure as? HostedLinkFailure.Failed)?.reason

sealed interface HomeLinkStatus {
    data object Normal : HomeLinkStatus
    data class Waiting(val recheckInMs: Long) : HomeLinkStatus
    data object Connecting : HomeLinkStatus
    data object NotLinked : HomeLinkStatus
    data class Down(val reason: String?) : HomeLinkStatus

    companion object {
        const val CONNECTING_GRACE_MS = 15_000L

        fun evaluate(
            isPaused: Boolean,
            isSetupDone: Boolean,
            hostedKind: HostedKind,
            hostedState: String,
            hasAddress: Boolean,
            hostedError: String?,
            connectingSinceMs: Long?,
            lastFailure: HostedLinkFailure,
            nowMs: Long,
            connectingGraceMs: Long = CONNECTING_GRACE_MS,
        ): HomeLinkStatus {
            if (isPaused || !isSetupDone || hostedKind !is HostedKind.Gateway) return Normal
            return when (AddressCheck.build(hostedState, hostedKind, hasAddress).state) {
                AddressCheck.State.READY, AddressCheck.State.OFF -> Normal
                AddressCheck.State.NOT_LINKED -> NotLinked
                AddressCheck.State.FAILED -> Down(findReason(hostedError, lastFailure))
                AddressCheck.State.CONNECTING -> when {
                    lastFailure is HostedLinkFailure.Failed -> Down(lastFailure.reason)
                    connectingSinceMs == null -> Normal
                    else -> {
                        val elapsed = (nowMs - connectingSinceMs).coerceAtLeast(0L)
                        if (elapsed >= connectingGraceMs) Connecting else Waiting(connectingGraceMs - elapsed)
                    }
                }
            }
        }
    }
}

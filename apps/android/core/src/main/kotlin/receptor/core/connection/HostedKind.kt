package receptor.core.connection

import receptor.core.FailureRecorder

sealed interface HostedKind {
    data class Gateway(val base: String) : HostedKind
    data object Off : HostedKind
    data object Unusable : HostedKind

    companion object {
        const val GATEWAY = "gateway"

        fun parse(kind: String?, gatewayUrl: String?, recordFailure: FailureRecorder): HostedKind = when {
            kind.isNullOrEmpty() -> Off
            kind != GATEWAY -> Unusable
            else -> PublicOrigin.findGateway(gatewayUrl, recordFailure)?.let { Gateway(it.base) } ?: Unusable
        }
    }
}

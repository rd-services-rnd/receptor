package receptor.core.auth

import receptor.core.FailureRecorder
import receptor.core.agents.PhoneAddition
import receptor.core.gateway.GatewayApproval

@ConsistentCopyVisibility
data class SignInSource private constructor(val value: String, val approval: GatewayApproval? = null, val addition: PhoneAddition? = null) {
    val isFromOwner: Boolean get() = addition != null

    fun findPeer(): String? = value.takeIf { it.startsWith(PEER_PREFIX) }?.removePrefix(PEER_PREFIX)

    companion object {
        private const val APPROVAL_PREFIX = "approval:"
        private const val PEER_PREFIX = "peer:"
        private const val OWNER = "owner"
        private const val MAX_ADDRESS_LENGTH = 64

        val PUBLIC = SignInSource("public")
        val GATEWAY = SignInSource("gateway")
        val UNREPORTED = SignInSource("unreported")

        fun fromGateway(raw: String?, recordFailure: FailureRecorder = {}): SignInSource = if (raw == null) GATEWAY else parse(APPROVAL_PREFIX + raw, recordFailure)

        fun ofOwner(addition: PhoneAddition): SignInSource = SignInSource(OWNER, addition = addition)

        fun ofPeer(address: String): SignInSource = SignInSource(PEER_PREFIX + address.take(MAX_ADDRESS_LENGTH))

        fun parse(raw: String?, recordFailure: FailureRecorder = {}): SignInSource = when {
            raw != null && raw.startsWith(APPROVAL_PREFIX) -> GatewayApproval.parse(raw.removePrefix(APPROVAL_PREFIX), recordFailure)?.let { SignInSource(raw, it) } ?: GATEWAY
            raw == PUBLIC.value -> PUBLIC
            raw == GATEWAY.value -> GATEWAY
            raw != null && raw.startsWith(PEER_PREFIX) && raw.length in PEER_PREFIX.length + 1..PEER_PREFIX.length + MAX_ADDRESS_LENGTH -> SignInSource(raw)
            else -> UNREPORTED
        }
    }
}

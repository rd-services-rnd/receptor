package receptor.core.connection

import receptor.core.gateway.GatewaySignIn
import receptor.core.wire.RuntimeHeartbeat

data class AddressCheck(val state: State, val isSignInOffered: Boolean) {
    enum class State { READY, CONNECTING, FAILED, OFF, NOT_LINKED }

    companion object {
        fun build(
            hostedState: String,
            hostedKind: HostedKind,
            hasAddress: Boolean,
            signIn: GatewaySignIn = GatewaySignIn.None,
            isGivingUp: Boolean = false,
        ): AddressCheck {
            val state = when (hostedState) {
                RuntimeHeartbeat.HOSTED_ASLEEP -> State.READY
                RuntimeHeartbeat.HOSTED_CONNECTING -> State.CONNECTING
                RuntimeHeartbeat.HOSTED_FAILED -> State.FAILED
                RuntimeHeartbeat.HOSTED_NOT_LINKED -> State.NOT_LINKED
                else -> State.OFF
            }
            val isGateway = hostedKind is HostedKind.Gateway
            return AddressCheck(state, isGateway && GatewaySignIn.isOffered(hostedKind, hostedState, hasAddress, signIn, isGivingUp))
        }
    }
}

package receptor.server.hosted

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.agents.AgentPhonesCalls
import receptor.core.connection.HostedKind
import receptor.core.gateway.GatewaySignIn

sealed interface HostedEnrolPass {
    data object None : HostedEnrolPass

    data class SignIn(val granted: GatewaySignIn.Granted) : HostedEnrolPass {
        fun toEnrolFields(): JsonObject = buildJsonObject {
            put(KIND, HostedKind.GATEWAY)
            put(GRANT, granted.grant.value)
            put(VERIFIER, granted.verifier)
            put(AgentPhonesCalls.JOINS_AGENTS, true)
        }
    }

    companion object {
        private const val KIND = "kind"
        private const val GRANT = "grant"
        private const val VERIFIER = "verifier"

        fun ofSignIn(signIn: GatewaySignIn): HostedEnrolPass = if (signIn is GatewaySignIn.Granted) SignIn(signIn) else None
    }
}

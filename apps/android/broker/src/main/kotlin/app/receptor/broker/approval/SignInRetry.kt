package app.receptor.broker.approval

import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import receptor.core.abilities.AbilityId
import receptor.core.auth.PendingAuthorization
import receptor.core.connect.SignInCollection
import receptor.core.policy.AgentMode
import receptor.core.policy.ModeView

data class SignInRetry(
    val agent: OwnerPermissions.Agent,
    val mode: AgentMode,
    val excluded: Set<AbilityId> = emptySet(),
    val offer: SignInOffer? = null,
) {
    companion object {
        internal fun find(app: BrokerApp, pending: PendingAuthorization): SignInRetry? {
            val connection = pending.reconnect ?: return null
            if (!SignInCollection.wasNeverCollected(connection, app.runtimeHeartbeat?.ready, app.clock.now())) return null
            val agent = OwnerPermissions.findAgent(app, connection.id)?.let { OwnerPermissions.Agent(connection, it) } ?: return null
            val offer = SignInOffer.findAgain(app, connection.id)
            return build(agent, offer, SignInOffer.listShared(app, offer).filterNot { app.prefs.isAgentAbilityOn(connection.id, it) }.toSet())
        }

        fun build(agent: OwnerPermissions.Agent, offer: SignInOffer?, excluded: Set<AbilityId>): SignInRetry? {
            val mode = (agent.record.view as? ModeView.Named)?.mode?.takeUnless { it.settings.code.runsCode } ?: return null
            return SignInRetry(agent, mode, excluded, offer)
        }
    }
}

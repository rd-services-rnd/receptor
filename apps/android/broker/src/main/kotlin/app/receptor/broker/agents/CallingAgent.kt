package app.receptor.broker.agents

import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.asContextElement
import receptor.core.policy.AgentSettings
import receptor.core.policy.RiskyAbilityId

object CallingAgent {
    private sealed interface Current {
        data object None : Current
        class Agent(val connectionId: String, val findSettings: (String) -> AgentSettings?) : Current
    }

    private val current = ThreadLocal.withInitial<Current> { Current.None }

    fun toContextElement(connectionId: String?, findSettings: (String) -> AgentSettings?): ThreadContextElement<*> =
        current.asContextElement(connectionId?.let { Current.Agent(it, findSettings) } ?: Current.None)

    fun canUseRiskyAbility(ability: RiskyAbilityId): Boolean = when (val caller = current.get()) {
        Current.None -> false
        is Current.Agent -> ability in caller.findSettings(caller.connectionId)?.riskyAbilities.orEmpty()
    }
}

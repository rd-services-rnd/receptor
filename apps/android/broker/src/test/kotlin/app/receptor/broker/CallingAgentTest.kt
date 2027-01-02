package app.receptor.broker

import app.receptor.broker.agents.CallingAgent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentSettings
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals

class CallingAgentTest {
    private fun listUsable() = RiskyAbilityId.entries.filter(CallingAgent::canUseRiskyAbility)

    @Test fun `each risky check reads the calling agent's own abilities as they are now`() = runBlocking {
        var settings: AgentSettings? = AgentMode.FULL_ACCESS.settings
        val context = CallingAgent.toContextElement("agent") { id ->
            assertEquals("agent", id)
            settings
        }
        assertEquals(emptyList(), listUsable())
        withContext(context) {
            assertEquals(RiskyAbilityId.entries, listUsable())
            settings = AgentMode.CAREFUL.settings.copy(riskyAbilities = setOf(RiskyAbilityId.READ_CODES, RiskyAbilityId.SELF_APPROVE))
            withContext(Dispatchers.Default) {
                assertEquals(listOf(RiskyAbilityId.READ_CODES, RiskyAbilityId.SELF_APPROVE), listUsable())
                settings = null
                assertEquals(emptyList(), listUsable())
            }
        }
        assertEquals(emptyList(), listUsable())
    }
}

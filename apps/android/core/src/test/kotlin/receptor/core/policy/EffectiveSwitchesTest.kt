package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class EffectiveSwitchesTest {
    @Test fun aSwitchWorksOnlyWhereItChangesWhatTheAgentDoes() {
        val everything = EffectiveSwitches(anyApp = true, code = true, asking = true)
        assertEquals(
            mapOf(
                AgentMode.ASK_ME_FIRST to EffectiveSwitches(anyApp = true, code = false, asking = false),
                AgentMode.READ_ONLY to EffectiveSwitches(anyApp = false, code = true, asking = false),
                AgentMode.CAREFUL to everything,
                AgentMode.TRUSTED to everything,
                AgentMode.AUTOPILOT to everything,
                AgentMode.FULL_ACCESS to everything,
            ),
            AgentMode.entries.associateWith { EffectiveSwitches.build(it.settings) },
        )
    }

    @Test fun theAskingSwitchesWorkExactlyWhenTurningThemAllOffSendsSomethingUnasked() {
        AgentMode.entries.forEach { mode ->
            val noAsking = mode.settings.copy(asking = emptySet())
            assertEquals(noAsking.sendsUnasked.isNotEmpty(), EffectiveSwitches.build(noAsking).asking, mode.key)
        }
    }
}

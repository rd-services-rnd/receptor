package receptor.core.policy

import receptor.core.cli.Outbound
import kotlin.test.Test
import kotlin.test.assertEquals

class AgentStatusTest {
    @Test fun statusShowsTheAgentsOwnModeKeyCodeAndInternet() {
        assertEquals(
            AgentMode.entries.map { listOf("mode" to it.key, "code" to it.settings.code.key, "internet" to it.settings.internet.key) },
            AgentMode.entries.map { AgentStatus.listFields(AgentRecord.build(it)) },
        )
    }

    @Test fun aCustomAgentShowsCustomEvenWhenItsSettingsMatchAMode() {
        val custom = AgentChange.SetAsking(Outbound.TEXTS, false).plan(AgentRecord.build(AgentMode.CAREFUL)).after
        assertEquals(listOf("mode" to "custom", "code" to "none", "internet" to "off"), AgentStatus.listFields(custom))
        val sameAsTrusted = AgentRecord(ModeChoice.Custom, AgentMode.TRUSTED.settings)
        assertEquals(listOf("mode" to "custom", "code" to "offline", "internet" to "off"), AgentStatus.listFields(sameAsTrusted))
    }
}

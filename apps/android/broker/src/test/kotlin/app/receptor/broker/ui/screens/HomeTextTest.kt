package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.abilities.AbilityId
import receptor.core.activity.Fix
import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.ui.screens.home.HOME_SWITCH_LABEL
import app.receptor.broker.ui.screens.home.findWhereOffLine

class HomeTextTest {
    private fun text(id: Int, vararg args: Any): String = StringsXml.getText(id).format(*args)

    @Test fun `home shows agent counts and one line for an agent`() {
        assertEquals("Agents", text(R.string.abilities_agents))
        assertEquals("3 agents · used 1 min ago", text(R.string.home_agents_used_other, 3, "1 min ago"))
        assertEquals("1 agent · not used yet", text(R.string.home_agents_unused_one, 1))
        assertEquals("2 active · 1 paused", text(R.string.home_active_and_paused, 2, 1))
        assertEquals("1 active · 1 signed out", text(R.string.home_active_and_signed_out, 1, 1))
        assertEquals("1 active · 1 paused · 1 signed out", text(R.string.home_active_paused_and_signed_out, 1, 1, 1))
        assertEquals("Trusted · 1 min ago", text(R.string.common_agent_line, "Trusted", "1 min ago"))
        assertEquals("Paused · Trusted", text(R.string.connections_paused_mode, "Trusted"))
    }

    @Test fun `the top switch is named Receptor whether Receptor is on or paused`() {
        assertEquals("Receptor", text(HOME_SWITCH_LABEL))
    }

    @Test fun `the refusal card and the Activity line say the agent can't use the ability, for any ability title`() {
        assertEquals("Agent A can't use Location", text(R.string.common_agent_cant_use, "Agent A", "Location"))
        assertEquals("Agent A can't use Photos and files", text(R.string.common_agent_cant_use, "Agent A", "Photos and files"))
    }

    @Test fun `the refusal card says where the ability is off only when it is off on the whole phone`() {
        assertEquals("Off on this phone", text(checkNotNull(Fix.TurnOnPhoneAbility(AbilityId.LOCATION).findWhereOffLine())))
        assertEquals(null, Fix.TurnOnAgentAbility(AbilityId.LOCATION, "a").findWhereOffLine())
    }

    @Test fun `pause copy describes stopped jobs and names each target`() {
        assertEquals("Stops programs agents left running.", text(R.string.pause_jobs_line))
        assertEquals("Pause everything", text(R.string.pause_everything_action))
        assertEquals("Pause Agent A", text(R.string.pause_agent_action, "Agent A"))
        assertEquals("Paused Agent A", text(R.string.feed_paused_agent, "Agent A"))
    }
}

package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.agent.toRiskyAbilityLine
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals

class CustomTextTest {
    @Test fun `asking after reading names content from others and what it covers`() {
        assertEquals("Sends or changes after reading content from others", StringsXml.getText(R.string.custom_after_reading))
        assertEquals("Taps and typing follow each app's own settings.", StringsXml.getText(R.string.custom_after_reading_line))
    }

    @Test fun `each group of switches says what it is about`() {
        assertEquals("What Claude can do", StringsXml.getText(R.string.custom_can_do).format("Claude"))
        assertEquals("Ask before Claude", StringsXml.getText(R.string.custom_ask_before).format("Claude"))
        assertEquals("Risky abilities", StringsXml.getText(R.string.abilities_risky))
    }

    @Test fun `asking before everything and running code each say what they do to the other`() {
        assertEquals("Turns off running code", StringsXml.getText(R.string.custom_ask_everything_stops_code))
        assertEquals("Off while it asks before everything", StringsXml.getText(R.string.custom_run_code_asks))
    }

    @Test fun `a risky ability says when the phone's own switch is off and Camera says what it adds`() {
        val lines = listOf(true, false).flatMap { isOnForPhone ->
            listOf(RiskyAbilityId.SETTINGS, RiskyAbilityId.CAMERA).map { ability -> toRiskyAbilityLine(ability, isOnForPhone) { id, _ -> StringsXml.getText(id) } }
        }
        assertEquals(
            listOf(null, "Takes photos while Receptor isn't on screen", "Off on this phone", "Takes photos while Receptor isn't on screen · Off on this phone"),
            lines,
        )
    }

    @Test fun `the full access switch names the agents it reaches`() {
        assertEquals(
            "Agents you allow can use apps you hide here without asking.",
            StringsXml.getText(R.string.risk_line_full_access),
        )
    }
}

package receptor.core.abilities

import receptor.core.cli.Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AbilityChoiceTest {
    @Test fun `the phone switch is the ceiling`() {
        assertEquals(AbilityChoice.PHONE_OFF, AbilityChoice.build(false, false))
        assertEquals(AbilityChoice.PHONE_OFF, AbilityChoice.build(false, true))
        assertEquals(AbilityChoice.AGENT_OFF, AbilityChoice.build(true, false))
        assertEquals(AbilityChoice.ON, AbilityChoice.build(true, true))
    }

    @Test fun `refusals say which switch blocks access`() {
        val phone = AbilityChoice.PHONE_OFF.toRefusal("Location", "Agent B", "Sam")!!
        assertEquals(Reason.ABILITY_OFF, phone.refusal)
        assertEquals("Location is off.", phone.message)
        assertEquals(AbilitySwitch.PHONE, phone.blockingAbilitySwitch)
        assertEquals("Sam can turn it on in Receptor, under Abilities, Location. Receptor has shown them that you tried.", phone.hint)
        val agent = AbilityChoice.AGENT_OFF.toRefusal("Location", "Agent B", "Sam")!!
        assertEquals(Reason.ABILITY_OFF, agent.refusal)
        assertEquals("Location is off for Agent B.", agent.message)
        assertEquals(AbilitySwitch.AGENT, agent.blockingAbilitySwitch)
        assertEquals("Sam can turn it on in Receptor, on Agent B's page.", agent.hint)
        assertNull(AbilityChoice.ON.toRefusal("Location", "Agent B", "Sam"))
    }

    @Test fun `a blocking switch is found by the key the audit detail stores`() {
        assertEquals(listOf("phone", "agent"), AbilitySwitch.entries.map { it.key })
        AbilitySwitch.entries.forEach { assertEquals(it, AbilitySwitch.find(it.key)) }
        assertNull(AbilitySwitch.find(null))
        assertNull(AbilitySwitch.find("Location is off."))
    }
}

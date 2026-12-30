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
        val phone = AbilityChoice.PHONE_OFF.toRefusal(AbilityId.LOCATION, "Location", "Agent B")!!
        assertEquals(Reason.ABILITY_OFF, phone.refusal)
        assertEquals("Location is off.", phone.message)
        assertEquals(AbilitySwitch.PHONE, phone.blockingAbilitySwitch)
        assertEquals("To ask for it, run receptor perms request location --why \"<what you need it for>\".", phone.hint)
        val agent = AbilityChoice.AGENT_OFF.toRefusal(AbilityId.LOCATION, "Location", "Agent B")!!
        assertEquals(Reason.ABILITY_OFF, agent.refusal)
        assertEquals("Location is off for Agent B.", agent.message)
        assertEquals(AbilitySwitch.AGENT, agent.blockingAbilitySwitch)
        assertEquals("To ask for it, run receptor perms request location --why \"<what you need it for>\".", agent.hint)
        assertNull(AbilityChoice.ON.toRefusal(AbilityId.LOCATION, "Location", "Agent B"))
    }

    @Test fun `a blocking switch is found by the key the audit detail stores`() {
        assertEquals(listOf("phone", "agent"), AbilitySwitch.entries.map { it.key })
        AbilitySwitch.entries.forEach { assertEquals(it, AbilitySwitch.find(it.key)) }
        assertNull(AbilitySwitch.find(null))
        assertNull(AbilitySwitch.find("Location is off."))
    }
}

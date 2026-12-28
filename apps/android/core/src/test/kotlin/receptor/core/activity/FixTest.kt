package receptor.core.activity

import receptor.core.abilities.AbilityChoice
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilitySwitch
import receptor.core.cli.Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FixTest {
    private val actor = "c1"
    private val ability = AbilityId.MESSAGES

    private fun fix(
        reason: Reason? = Reason.ABILITY_OFF,
        blockingAbilitySwitch: AbilitySwitch? = null,
        isPhoneOn: Boolean = false,
        isAgentOn: Boolean? = null,
        canAct: Boolean? = null,
        requestId: String? = null,
        ability: AbilityId? = this.ability,
    ) = findFix(requestId, reason, actor, ability, blockingAbilitySwitch, { it == this.ability && isPhoneOn },
        { connectionId, id -> isAgentOn.takeIf { connectionId == actor && id == this.ability } },
        { connectionId -> canAct.takeIf { connectionId == actor } })

    @Test fun `an ability notice links to its current blocking switch`() {
        assertEquals(Fix.TurnOnPhoneAbility(ability), findAbilityFix(AbilityChoice.PHONE_OFF, ability, actor))
        assertEquals(Fix.TurnOnAgentAbility(ability, actor), findAbilityFix(AbilityChoice.AGENT_OFF, ability, actor))
        assertNull(findAbilityFix(AbilityChoice.ON, ability, actor))
    }

    @Test fun `phone refusals link while the phone switch is off`() {
        assertEquals(Fix.TurnOnPhoneAbility(ability), fix(blockingAbilitySwitch = AbilitySwitch.PHONE))
        assertNull(fix(blockingAbilitySwitch = AbilitySwitch.PHONE, isPhoneOn = true, isAgentOn = false))
    }

    @Test fun `agent refusals link to the same agent and ability while its switch is off`() {
        assertEquals(Fix.TurnOnAgentAbility(ability, actor),
            fix(blockingAbilitySwitch = AbilitySwitch.AGENT, isPhoneOn = true, isAgentOn = false))
        assertNull(fix(blockingAbilitySwitch = AbilitySwitch.AGENT, isPhoneOn = true, isAgentOn = true))
        assertNull(fix(blockingAbilitySwitch = AbilitySwitch.AGENT, isPhoneOn = true))
        assertNull(fix(blockingAbilitySwitch = AbilitySwitch.AGENT, isAgentOn = false))
    }

    @Test fun `refusals without a known blocking switch offer no switch action`() {
        assertNull(fix(ability = null, blockingAbilitySwitch = AbilitySwitch.PHONE))
        assertNull(fix())
        assertNull(fix(reason = null))
    }

    @Test fun `an android access refusal links to the ability's android access while both switches are on`() {
        assertEquals(Fix.AllowAndroidAccess(ability), fix(isPhoneOn = true))
        assertEquals(Fix.AllowAndroidAccess(ability), fix(isPhoneOn = true, isAgentOn = true))
        assertNull(fix(isPhoneOn = true, isAgentOn = false))
        assertNull(fix(isPhoneOn = false))
        assertNull(fix(ability = null, isPhoneOn = true))
    }

    @Test fun `read only refusals offer a mode change for an agent that still cannot act`() {
        assertEquals(Fix.ChangeMode(actor), fix(reason = Reason.READ_ONLY, canAct = false))
        assertNull(fix(reason = Reason.READ_ONLY, canAct = true))
        assertNull(fix(reason = Reason.READ_ONLY))
    }

    @Test fun `people refusals offer to add to people while messages are on`() {
        assertEquals(Fix.AddToPeople, fix(reason = Reason.NOT_IN_PEOPLE, isPhoneOn = true))
        assertNull(fix(reason = Reason.NOT_IN_PEOPLE))
    }

    @Test fun `a pending request takes precedence over any refusal`() {
        assertEquals(Fix.Review("r1"), fix(requestId = "r1", blockingAbilitySwitch = AbilitySwitch.PHONE))
    }

    @Test fun `remaining refusal kinds offer no action`() {
        val handled = setOf(Reason.ABILITY_OFF, Reason.READ_ONLY, Reason.NOT_IN_PEOPLE)
        Reason.entries.filterNot { it in handled }.forEach { reason ->
            assertNull(fix(reason = reason, blockingAbilitySwitch = AbilitySwitch.PHONE, canAct = false))
        }
    }
}

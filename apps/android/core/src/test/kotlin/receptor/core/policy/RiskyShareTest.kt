package receptor.core.policy

import receptor.core.auth.ConnectionKind
import receptor.core.policy.RiskyAbilityId.SELF_APPROVE
import receptor.core.policy.RiskyAbilityId.READ_CODES
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RiskyShareTest {
    private val custom = AgentRecord(ModeChoice.Custom, AgentMode.CAREFUL.settings.copy(riskyAbilities = setOf(READ_CODES)))
    private val careful = AgentRecord.build(AgentMode.CAREFUL)
    private val fullAccess = AgentRecord.build(AgentMode.FULL_ACCESS)

    private fun findUse(record: AgentRecord, openedForModeKey: String? = null, kind: ConnectionKind = ConnectionKind.OAuth) =
        RiskyShare.findUse(SELF_APPROVE, kind, record, openedForModeKey)

    @Test fun aCustomAgentIsChosenByTheOwner() {
        assertEquals(RiskyShare.Use.CHOSEN_BY_OWNER, findUse(custom))
    }

    @Test fun fullAccessAlreadyGivesTheAbilityWhicheverPageTheSheetOpensFrom() {
        assertEquals(RiskyShare.Use.GIVEN_BY_MODE, findUse(fullAccess))
        assertEquals(RiskyShare.Use.GIVEN_BY_MODE, findUse(fullAccess, openedForModeKey = fullAccess.view.key))
    }

    @Test fun anAgentInAnotherModeIsListedOnlyWhenItsOwnPageOpenedTheSheet() {
        AgentMode.entries.filter { it != AgentMode.FULL_ACCESS }.forEach { mode ->
            val record = AgentRecord.build(mode)
            assertNull(findUse(record), mode.key)
            assertEquals(RiskyShare.Use.CHOSEN_BY_OWNER, findUse(record, openedForModeKey = mode.key), mode.key)
        }
    }

    @Test fun anAgentWhoseModeChangedAfterItsPageOpenedTheSheetIsNoLongerListed() {
        assertNull(findUse(AgentRecord.build(AgentMode.READ_ONLY), openedForModeKey = careful.view.key))
    }

    @Test fun anAccessKeyThatCannotHoldTheAbilityIsNotListed() {
        val key = ConnectionKind.Key(ceiling = AgentMode.CAREFUL.key, hash = "hash")
        assertNull(findUse(custom, kind = key))
    }

    @Test fun aChoiceChangesOnlyThatAbility() {
        val on = RiskyShare.findPlan(SELF_APPROVE, RiskyShareChoice(custom.view.key, isOn = true), custom)
        assertEquals(custom.copy(settings = custom.settings.copy(riskyAbilities = setOf(READ_CODES, SELF_APPROVE))), on?.after)
        val off = RiskyShare.findPlan(READ_CODES, RiskyShareChoice(custom.view.key, isOn = false), custom)
        assertEquals(custom.copy(settings = custom.settings.copy(riskyAbilities = emptySet())), off?.after)
    }

    @Test fun aChoiceTheAgentAlreadyHasChangesNothing() {
        assertNull(RiskyShare.findPlan(READ_CODES, RiskyShareChoice(custom.view.key, isOn = true), custom))
        assertNull(RiskyShare.findPlan(SELF_APPROVE, RiskyShareChoice(custom.view.key, isOn = false), custom))
    }

    @Test fun anAgentThatChangedModeAfterTheOwnerChoseIsNotChanged() {
        assertNull(RiskyShare.findPlan(SELF_APPROVE, RiskyShareChoice(custom.view.key, isOn = true), careful))
        assertNull(RiskyShare.findPlan(SELF_APPROVE, RiskyShareChoice(careful.view.key, isOn = true), custom))
    }

    @Test fun aSwitchLeftOffNeverTakesAnAgentOutOfItsMode() {
        AgentMode.entries.forEach { mode ->
            val record = AgentRecord.build(mode)
            assertNull(RiskyShare.findPlan(SELF_APPROVE, RiskyShareChoice(record.view.key, isOn = false), record), mode.key)
        }
    }
}

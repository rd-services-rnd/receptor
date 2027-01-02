package receptor.core.policy

import receptor.core.cli.Outbound
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentSwitchChangeTest {
    private fun planFrom(settings: AgentSettings, change: AgentChange) = change.plan(AgentRecord(ModeChoice.Custom, settings))

    @Test fun eachSwitchChangesOnlyWhatItSaysAndOnlyWideningNeedsTheFingerprint() {
        val careful = AgentMode.CAREFUL.settings
        val askFirst = AgentMode.ASK_ME_FIRST.settings
        val withSelfApproval = careful.copy(riskyAbilities = setOf(RiskyAbilityId.SELF_APPROVE))
        listOf(
            Triple(careful, AgentChange.SetActs(false), careful.copy(canAct = false)) to false,
            Triple(careful.copy(canAct = false), AgentChange.SetActs(true), careful) to true,
            Triple(careful, AgentChange.SetAsksEveryStep(true), careful.copy(asksEveryStep = true)) to false,
            Triple(askFirst, AgentChange.SetAsksEveryStep(false), askFirst.copy(asksEveryStep = false)) to true,
            Triple(careful, AgentChange.SetCode(true), careful.copy(code = CodeAccess.OFFLINE, internet = InternetAccess.OFF)) to true,
            Triple(careful.copy(code = CodeAccess.OFFLINE), AgentChange.SetCode(false), careful) to false,
            Triple(careful, AgentChange.SetRiskyAbility(RiskyAbilityId.SELF_APPROVE, true), withSelfApproval) to true,
            Triple(withSelfApproval, AgentChange.SetRiskyAbility(RiskyAbilityId.SELF_APPROVE, false), careful) to false,
        ).forEach { (case, needsFingerprint) ->
            val (before, change, after) = case
            val plan = planFrom(before, change)
            assertEquals(after, plan.after.settings, change.toString())
            assertEquals(needsFingerprint, plan.needsFingerprint, change.toString())
        }
    }

    @Test fun askingBeforeEveryStepStopsCodeAndLeavesEverythingElse() {
        val full = AgentMode.FULL_ACCESS.settings
        val plan = AgentChange.SetAsksEveryStep(true).plan(AgentRecord.build(AgentMode.FULL_ACCESS))
        assertEquals(full.copy(asksEveryStep = true, code = CodeAccess.NONE, internet = InternetAccess.OFF), plan.after.settings)
        assertTrue(plan.stopsCode)
        assertFalse(plan.needsFingerprint)
    }

    @Test fun codeStaysOffWhenAskingBeforeEveryStepStops() {
        val asksEveryStep = AgentChange.SetAsksEveryStep(true).plan(AgentRecord.build(AgentMode.TRUSTED)).after
        assertEquals(CodeAccess.NONE, AgentChange.SetAsksEveryStep(false).plan(asksEveryStep).after.settings.code)
    }

    @Test fun codeCantBeTurnedOnWhileTheAgentAsksBeforeEveryStep() {
        assertFalse(AgentChange.SetCode(true).plan(AgentRecord.build(AgentMode.ASK_ME_FIRST)).isChange)
        assertFailsWith<IllegalArgumentException> { AgentMode.ASK_ME_FIRST.settings.copy(code = CodeAccess.OFFLINE) }
    }

    @Test fun turningCodeOnAgainKeepsTheInternetItHas() {
        assertFalse(AgentChange.SetCode(true).plan(AgentRecord.build(AgentMode.FULL_ACCESS)).isChange)
    }

    @Test fun everyPairOfModesNarrowsToSettingsThatCanExist() {
        AgentMode.entries.forEach { from ->
            AgentMode.entries.forEach { to ->
                val narrowed = from.settings.toNoWiderThan(to.settings)
                assertTrue(narrowed.isNarrowerOrEqual(from.settings) && narrowed.isNarrowerOrEqual(to.settings), "$from $to")
            }
        }
    }

    @Test fun aCustomAgentReachesEverySettingOfFullAccessOneSwitchAtATime() {
        val switches = Outbound.entries.map { AgentChange.SetAsking(it, false) } +
            listOf(AgentChange.SetActs(true), AgentChange.SetAnyApp(true), AgentChange.SetAsksAfterReading(false), AgentChange.SetCode(true), AgentChange.SetInternet(InternetAccess.ANY_SITE)) +
            RiskyAbilityId.entries.map { AgentChange.SetRiskyAbility(it, true) }
        val reached = switches.fold(AgentRecord.build(AgentMode.READ_ONLY)) { record, change -> change.plan(record).after }
        assertEquals(AgentMode.FULL_ACCESS.settings, reached.settings)
        assertEquals(ModeView.Custom(AgentMode.FULL_ACCESS), reached.view)
    }

    @Test fun narrowingKeepsOnlyTheRiskyAbilitiesBothSidesHave() {
        val codes = AgentMode.CAREFUL.settings.copy(riskyAbilities = setOf(RiskyAbilityId.READ_CODES, RiskyAbilityId.PASS_CODES))
        val readAndSelfApproval = AgentMode.CAREFUL.settings.copy(riskyAbilities = setOf(RiskyAbilityId.READ_CODES, RiskyAbilityId.SELF_APPROVE))
        assertEquals(setOf(RiskyAbilityId.READ_CODES), codes.toNoWiderThan(readAndSelfApproval).riskyAbilities)
        assertFalse(codes.isNarrowerOrEqual(readAndSelfApproval))
        assertFalse(readAndSelfApproval.isNarrowerOrEqual(codes))
        assertTrue(codes.isNarrowerOrEqual(AgentMode.FULL_ACCESS.settings))
    }
}

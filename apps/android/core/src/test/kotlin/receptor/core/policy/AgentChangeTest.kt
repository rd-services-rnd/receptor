package receptor.core.policy

import receptor.core.cli.Outbound
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentChangeTest {
    @Test fun everyModeThatGivesMoreSomewhereNeedsTheFingerprintAndNoneDoesFromFullAccess() {
        assertEquals(
            listOf(AgentMode.ASK_ME_FIRST, AgentMode.CAREFUL, AgentMode.TRUSTED, AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS),
            AgentChange.listModesNeedingFingerprint(AgentRecord.build(AgentMode.READ_ONLY)),
        )
        assertEquals(
            listOf(AgentMode.READ_ONLY, AgentMode.CAREFUL, AgentMode.TRUSTED, AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS),
            AgentChange.listModesNeedingFingerprint(AgentRecord.build(AgentMode.ASK_ME_FIRST)),
        )
        assertEquals(emptyList(), AgentChange.listModesNeedingFingerprint(AgentRecord.build(AgentMode.FULL_ACCESS)))
    }

    @Test fun anySingleChangeFromAModeMakesTheAgentCustom() {
        val after = AgentChange.SetAsking(Outbound.TEXTS, false).plan(AgentRecord.build(AgentMode.CAREFUL)).after
        assertEquals(ModeChoice.Custom, after.choice)
        assertEquals(ModeView.Custom(null), after.view)
        assertEquals(AgentMode.CAREFUL.settings.asking - Outbound.TEXTS, after.settings.asking)
    }

    @Test fun narrowingOneThingInFullAccessKeepsTheRiskyAbilitiesAndNeedsNoFingerprint() {
        val full = AgentRecord.build(AgentMode.FULL_ACCESS)
        val changes = listOf(
            AgentChange.SetAsking(Outbound.TEXTS, true),
            AgentChange.SetAsksAfterReading(true),
            AgentChange.SetAnyApp(false),
            AgentChange.SetActs(false),
            AgentChange.SetAsksEveryStep(true),
            AgentChange.SetCode(false),
            AgentChange.SetInternet(InternetAccess.ALLOWED_SITES),
            AgentChange.SetInternet(InternetAccess.OFF),
        )
        changes.forEach { change ->
            val plan = change.plan(full)
            assertEquals(ModeChoice.Custom, plan.after.choice, change.toString())
            assertEquals(RiskyAbilityId.entries.toSet(), plan.after.settings.riskyAbilities, change.toString())
            assertFalse(plan.needsFingerprint, change.toString())
        }
    }

    @Test fun aSingleChangeThatChangesNothingKeepsTheMode() {
        val before = AgentRecord.build(AgentMode.CAREFUL)
        val plan = AgentChange.SetAsking(Outbound.TEXTS, true).plan(before)
        assertEquals(before, plan.after)
        assertFalse(plan.isChange)
    }

    @Test fun customWithTheSettingsOfAModeIsCustomSameAsThatMode() {
        val careful = AgentRecord.build(AgentMode.CAREFUL)
        val custom = AgentChange.SetAnyApp(true).plan(careful).after
        val back = AgentChange.SetAnyApp(false).plan(AgentRecord(ModeChoice.Custom, custom.settings)).after
        assertEquals(ModeView.Custom(AgentMode.CAREFUL), back.view)
        assertEquals(ModeView.Custom(AgentMode.TRUSTED), AgentRecord(ModeChoice.Named(AgentMode.CAREFUL), AgentMode.TRUSTED.settings).view)
        assertEquals(ModeView.Named(AgentMode.CAREFUL), careful.view)
    }

    @Test fun internetMovesACodeRunningAgentAlongOffAllowedSitesAnySiteAndWideningAsksForTheFingerprint() {
        val allowed = AgentChange.SetInternet(InternetAccess.ALLOWED_SITES).plan(AgentRecord.build(AgentMode.TRUSTED))
        assertEquals(CodeAccess.OFFLINE, allowed.after.settings.code)
        assertEquals(InternetAccess.ALLOWED_SITES, allowed.after.settings.internet)
        assertEquals(ModeChoice.Custom, allowed.after.choice)
        assertTrue(allowed.needsFingerprint)

        val anySite = AgentChange.SetInternet(InternetAccess.ANY_SITE).plan(allowed.after)
        assertEquals(CodeAccess.ONLINE, anySite.after.settings.code)
        assertEquals(InternetAccess.ANY_SITE, anySite.after.settings.internet)
        assertTrue(anySite.needsFingerprint)

        val backToAllowed = AgentChange.SetInternet(InternetAccess.ALLOWED_SITES).plan(anySite.after)
        assertEquals(CodeAccess.OFFLINE, backToAllowed.after.settings.code)
        assertEquals(InternetAccess.ALLOWED_SITES, backToAllowed.after.settings.internet)
        assertFalse(backToAllowed.needsFingerprint)

        val off = AgentChange.SetInternet(InternetAccess.OFF).plan(backToAllowed.after)
        assertEquals(CodeAccess.OFFLINE, off.after.settings.code)
        assertEquals(InternetAccess.OFF, off.after.settings.internet)
        assertEquals(ModeView.Custom(AgentMode.TRUSTED), off.after.view)
        assertFalse(off.needsFingerprint)
    }

    @Test fun internetChangesNothingForAnAgentWithoutCode() {
        val careful = AgentRecord.build(AgentMode.CAREFUL)
        assertFalse(AgentChange.SetInternet(InternetAccess.ALLOWED_SITES).plan(careful).isChange)
        assertFalse(AgentChange.SetInternet(InternetAccess.ANY_SITE).plan(careful).isChange)
    }

    @Test fun choosingAModeWritesItsSettingsAndName() {
        val after = AgentChange.UseMode(AgentMode.AUTOPILOT).plan(AgentRecord(ModeChoice.Custom, AgentMode.READ_ONLY.settings)).after
        assertEquals(AgentRecord.build(AgentMode.AUTOPILOT), after)
    }

    @Test fun backToCarefulNarrowsEachSettingAndKeepsANarrowerAgentAsItWas() {
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), AgentChange.NarrowTo(AgentMode.CAREFUL).plan(AgentRecord.build(AgentMode.FULL_ACCESS)).after)
        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), AgentChange.NarrowTo(AgentMode.CAREFUL).plan(AgentRecord.build(AgentMode.READ_ONLY)).after)
        assertEquals(AgentRecord.build(AgentMode.ASK_ME_FIRST), AgentChange.NarrowTo(AgentMode.CAREFUL).plan(AgentRecord.build(AgentMode.ASK_ME_FIRST)).after)
        val customNarrower = AgentRecord(ModeChoice.Custom, AgentMode.READ_ONLY.settings.copy(asksEveryStep = true))
        assertEquals(customNarrower, AgentChange.NarrowTo(AgentMode.CAREFUL).plan(customNarrower).after)
    }

    @Test fun movingDownFromCodeStopsCodeAndMovingBetweenCodeModesDoesNot() {
        assertTrue(AgentChange.UseMode(AgentMode.CAREFUL).plan(AgentRecord.build(AgentMode.TRUSTED)).stopsCode)
        assertFalse(AgentChange.UseMode(AgentMode.TRUSTED).plan(AgentRecord.build(AgentMode.AUTOPILOT)).stopsCode)
        assertFalse(AgentChange.UseMode(AgentMode.TRUSTED).plan(AgentRecord.build(AgentMode.CAREFUL)).stopsCode)
    }

    @Test fun theAfterReadingSwitchChangesOnlyThatAndGoesBack() {
        listOf(AgentMode.CAREFUL, AgentMode.TRUSTED, AgentMode.AUTOPILOT).forEach { mode ->
            val turned = !mode.settings.asksAfterReading
            val changed = AgentChange.SetAsksAfterReading(turned).plan(AgentRecord.build(mode)).after
            assertEquals(AgentRecord(ModeChoice.Custom, mode.settings.copy(asksAfterReading = turned)), changed)
            assertEquals(ModeView.Custom(null), changed.view)
            assertEquals(ModeView.Custom(mode), AgentChange.SetAsksAfterReading(!turned).plan(changed).after.view)
        }
    }
}

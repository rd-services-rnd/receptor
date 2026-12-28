package app.receptor.broker

import receptor.core.cli.Outbound
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeChoice
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.RiskyAbilityId
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnerPermissionWritesTest : OwnerPermissionWritesFixture() {
    private val singles: List<AgentChange> = listOf(true, false).flatMap { isOn ->
        Outbound.entries.map { AgentChange.SetAsking(it, isOn) } + AgentChange.SetAsksAfterReading(isOn) + AgentChange.SetAnyApp(isOn) +
            AgentChange.SetActs(isOn) + AgentChange.SetAsksEveryStep(isOn) + AgentChange.SetCode(isOn) + RiskyAbilityId.entries.map { AgentChange.SetRiskyAbility(it, isOn) }
    } + InternetAccess.entries.map(AgentChange::SetInternet)
    private val everyChange: List<AgentChange> = AgentMode.entries.map(AgentChange::UseMode) + singles

    @Test fun everyWritePathStoresCustomOrTheModeItChose() {
        AgentMode.entries.forEach { start ->
            everyChange.forEach { change ->
                startFrom(start)
                writes.ask(change, ownerWho(fingerprints = true))
                val plan = change.plan(AgentRecord.build(start))
                val expected = when {
                    change is AgentChange.UseMode -> ModeChoice.Named(change.mode)
                    plan.isChange -> ModeChoice.Custom
                    else -> ModeChoice.Named(start)
                }
                assertEquals(expected, record!!.choice, "$change from ${start.key}")
            }
        }
    }

    @Test fun nothingWidensWithoutTheFingerprintCallback() {
        AgentMode.entries.forEach { start ->
            everyChange.forEach { change ->
                startFrom(start)
                writes.ask(change, ownerWho(fingerprints = false))
                assertTrue(record!!.settings.isNarrowerOrEqual(start.settings), "$change from ${start.key}")
                if (change.plan(AgentRecord.build(start)).needsFingerprint) assertEquals(AgentRecord.build(start), record, "$change from ${start.key}")
            }
        }
    }

    @Test fun narrowingNeverAsksForTheFingerprint() {
        AgentMode.entries.forEach { start ->
            everyChange.filter { !it.plan(AgentRecord.build(start)).needsFingerprint }.forEach { change ->
                startFrom(start)
                writes.ask(change, ownerWho(fingerprints = false))
                assertFalse("fingerprint" in events, "$change from ${start.key}")
                assertEquals(change.plan(AgentRecord.build(start)).after, record, "$change from ${start.key}")
            }
        }
    }

    @Test fun movingTheLastCodeRunnerDownWaitsForTheOwnerToConfirm() {
        startFrom(AgentMode.TRUSTED)
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = false, confirmsProgramsStop = false))
        assertEquals(AgentRecord.build(AgentMode.TRUSTED), record)
        assertEquals(listOf("shell-off"), events)

        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = false))
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), record)
        assertFalse("fingerprint" in events)
    }

    @Test fun movingDownWhileAnotherAgentRunsCodeNeedsNoConfirmation() {
        startFrom(AgentMode.TRUSTED)
        othersRunCode = true
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = false))
        assertEquals(listOf("save", "mode.set Claude: Trusted to Careful"), events)
    }

    @Test fun aModeChangeSavesAndThenRecordsTheAgentAndBothModes() {
        startFrom(AgentMode.READ_ONLY)
        writes.ask(AgentChange.UseMode(AgentMode.FULL_ACCESS), ownerWho(fingerprints = true))
        assertEquals(listOf("move up to full_access", "fingerprint", "setup online1", "save", "mode.set Claude: Read only to Full access"), events)
    }

    @Test fun aSignInMoveSavesTheModeAfterItsSandboxSetupWithoutRecordingAModeChange() {
        startFrom(AgentMode.READ_ONLY)
        writes.moveToSignInMode(AgentMode.TRUSTED) { _, _ -> error("a slot is free") }
        assertEquals(listOf("setup offline1", "save"), events)
        assertEquals(AgentRecord.build(AgentMode.TRUSTED), record)
        assertEquals(1, afterWriteCount)
    }

    @Test fun aSignInMoveSavedWhenALaterSetupFinishesRecordsNoModeChange() {
        startFrom(AgentMode.READ_ONLY)
        setupSucceeds = false
        writes.moveToSignInMode(AgentMode.AUTOPILOT) { _, _ -> error("a slot is free") }
        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), record)
        finishSetup(pendingSetups.single())
        assertEquals(listOf("setup offline1", "save"), events)
        assertEquals(AgentRecord.build(AgentMode.AUTOPILOT), record)
        assertEquals(1, afterWriteCount)
    }

    @Test fun aSignInMoveThatNeedsNoNewSandboxSavesAtOnceWithoutRecordingAModeChange() {
        startFrom(AgentMode.TRUSTED)
        writes.moveToSignInMode(AgentMode.AUTOPILOT) { _, _ -> error("the sandbox stays") }
        assertEquals(listOf("save"), events)
        assertEquals(AgentRecord.build(AgentMode.AUTOPILOT), record)
        assertEquals(1, afterWriteCount)
    }

    @Test fun aSignInMoveThatLowersInternetStillClosesOpenEgress() {
        startFrom(AgentMode.FULL_ACCESS)
        writes.moveToSignInMode(AgentMode.AUTOPILOT) { _, _ -> error("a slot is free") }
        assertEquals(listOf("setup offline1", "save"), events)
        assertEquals(1, egressCloseCount)
    }

    @Test fun aSingleChangeRecordsItselfAndMakesTheAgentCustom() {
        startFrom(AgentMode.CAREFUL)
        writes.ask(AgentChange.SetAsking(Outbound.TEXTS, false), ownerWho(fingerprints = true))
        assertEquals(listOf("fingerprint", "save", "single ${AgentChange.SetAsking(Outbound.TEXTS, false)}"), events)
        assertEquals(ModeChoice.Custom, record!!.choice)
    }

    @Test fun aChangeThatChangesNothingSavesNothingAndStillFinishes() {
        startFrom(AgentMode.CAREFUL)
        val told = mutableListOf<String>()
        writes.ask(AgentChange.SetAsking(Outbound.TEXTS, true), ownerWho(fingerprints = false)) { told += "applied" }
        assertEquals(emptyList(), events)
        assertEquals(listOf("applied"), told)
    }

    @Test fun anAgentWithNoRecordIsLeftAlone() {
        record = null
        writes.ask(AgentChange.UseMode(AgentMode.FULL_ACCESS), ownerWho(fingerprints = true))
        assertEquals(emptyList(), events)
    }

    @Test fun aMoveUpWithNoFreeSlotShowsItsSheetWithNoWayToMove() {
        startFrom(AgentMode.CAREFUL)
        sandboxPlan = { SandboxPlan.Refuse(it) }
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = true))
        assertEquals(listOf("move up to trusted, no slot"), events)
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), record)
    }

    @Test fun aNarrowingMoveWithNoFreeSlotIsRefusedBeforeAnything() {
        startFrom(AgentMode.FULL_ACCESS)
        sandboxPlan = { SandboxPlan.Refuse(it) }
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = true))
        assertEquals(listOf("no offline sandbox"), events)
        assertEquals(AgentRecord.build(AgentMode.FULL_ACCESS), record)
    }

    @Test fun aMoveUpShowsItsSheetThenAsksForTheFingerprintThenSetsUpTheSandboxThenSaves() {
        startFrom(AgentMode.CAREFUL)
        writes.ask(AgentChange.UseMode(AgentMode.AUTOPILOT), ownerWho(fingerprints = true))
        assertEquals(listOf("move up to autopilot", "fingerprint", "setup offline1", "save", "mode.set Claude: Careful to Autopilot"), events)
    }

    @Test fun cancellingTheMoveUpSheetChangesNothing() {
        startFrom(AgentMode.CAREFUL)
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = true, confirmsMoveUp = false))
        assertEquals(listOf("move up to trusted"), events)
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), record)
    }

    @Test fun movingUpBetweenCodeModesUsesTheMoveUpSheetInsteadOfTheProgramsStopSheet() {
        startFrom(AgentMode.TRUSTED)
        everyCodeChangeStopsPrograms = true
        writes.ask(AgentChange.UseMode(AgentMode.FULL_ACCESS), ownerWho(fingerprints = true, confirmsProgramsStop = false))
        assertEquals(listOf("move up to full_access", "fingerprint", "setup online1", "save", "mode.set Claude: Trusted to Full access"), events)
    }

    @Test fun aSetupThatDoesNotFinishLeavesTheMode() {
        startFrom(AgentMode.CAREFUL)
        setupSucceeds = false
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = true))
        assertEquals(listOf("move up to trusted", "fingerprint", "setup offline1"), events)
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), record)
    }

    @Test fun savingAnotherModeCancelsThePendingSetup() {
        startFrom(AgentMode.READ_ONLY)
        setupSucceeds = false
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = true))
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = true))
        assertTrue(pendingSetups.isEmpty())
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), record)
    }

    @Test fun savingAnotherModeCancelsASetupRetry() {
        startFrom(AgentMode.READ_ONLY)
        retryPending = true
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = true))
        assertFalse(retryPending)
    }

    @Test fun turningOnAnySiteWithoutAConfirmSheetSkipsBothExtraSheetsAndMovesTheSandbox() {
        startFrom(AgentMode.TRUSTED)
        everyCodeChangeStopsPrograms = true
        writes.ask(AgentChange.SetInternet(InternetAccess.ANY_SITE), ownerWho(fingerprints = true), confirmInternet = false)
        assertEquals(listOf("fingerprint", "setup online1", "save", "single ${AgentChange.SetInternet(InternetAccess.ANY_SITE)}"), events)
        assertEquals(CodeAccess.ONLINE, record!!.settings.code)
        assertEquals(InternetAccess.ANY_SITE, record!!.settings.internet)
    }

    @Test fun turningOnAnySiteShowsItsSheetThenTheFingerprintThenMovesTheSandbox() {
        startFrom(AgentMode.TRUSTED)
        writes.ask(AgentChange.SetInternet(InternetAccess.ANY_SITE), ownerWho(fingerprints = true))
        assertEquals(listOf("internet sheet", "fingerprint", "setup online1", "save", "single ${AgentChange.SetInternet(InternetAccess.ANY_SITE)}"), events)
        assertEquals(CodeAccess.ONLINE, record!!.settings.code)
        assertEquals(InternetAccess.ANY_SITE, record!!.settings.internet)
    }

    @Test fun wideningToAllowedSitesAsksForTheFingerprintWithoutMovingTheSandbox() {
        startFrom(AgentMode.TRUSTED)
        writes.ask(AgentChange.SetInternet(InternetAccess.ALLOWED_SITES), ownerWho(fingerprints = true))
        assertEquals(listOf("fingerprint", "save", "single ${AgentChange.SetInternet(InternetAccess.ALLOWED_SITES)}"), events)
        assertEquals(CodeAccess.OFFLINE, record!!.settings.code)
        assertEquals(InternetAccess.ALLOWED_SITES, record!!.settings.internet)
    }

    @Test fun turningOffInternetMovesTheSandboxWithoutTheFingerprint() {
        record = AgentChange.SetInternet(InternetAccess.ANY_SITE).plan(AgentRecord.build(AgentMode.TRUSTED)).after
        events.clear()
        writes.ask(AgentChange.SetInternet(InternetAccess.OFF), ownerWho(fingerprints = false))
        assertEquals(listOf("setup offline1", "save", "single ${AgentChange.SetInternet(InternetAccess.OFF)}"), events)
    }

    @Test fun goingOfflineTellsTheOwnerTheFilesMoveFromTheOnlineSandbox() {
        record = AgentChange.SetInternet(InternetAccess.ANY_SITE).plan(AgentRecord.build(AgentMode.TRUSTED)).after
        everyCodeChangeStopsPrograms = true
        sandboxPlan = { SandboxPlan.Reuse(SandboxSlot.OFFLINE1, filesFrom = SandboxSlot.ONLINE1) }
        events.clear()
        writes.ask(AgentChange.SetInternet(InternetAccess.OFF), ownerWho(fingerprints = false))
        assertEquals(listOf("shell-off, files from online1", "setup offline1", "save", "single ${AgentChange.SetInternet(InternetAccess.OFF)}"), events)
    }

    @Test fun movingDownWithASandboxAsksWhetherToKeepItsFiles() {
        startFrom(AgentMode.TRUSTED)
        hasSandbox = true
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = false, keepsFiles = null))
        assertEquals(listOf("files sheet to careful"), events)
        assertEquals(AgentRecord.build(AgentMode.TRUSTED), record)
        events.clear()
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = false, keepsFiles = true))
        assertEquals(listOf("files sheet to careful", "keep", "save", "mode.set Claude: Trusted to Careful"), events)
        startFrom(AgentMode.TRUSTED)
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = false, keepsFiles = false))
        assertEquals(listOf("files sheet to careful", "delete", "save", "mode.set Claude: Trusted to Careful"), events)
    }

    @Test fun turningOffInternetFromAllowedSitesClosesOpenEgressWithoutStoppingPrograms() {
        startFrom(AgentMode.AUTOPILOT)
        hasSandbox = true
        everyCodeChangeStopsPrograms = true
        writes.ask(AgentChange.SetInternet(InternetAccess.OFF), ownerWho(fingerprints = false))
        assertEquals(listOf("save", "single ${AgentChange.SetInternet(InternetAccess.OFF)}"), events)
        assertEquals(1, egressCloseCount)
        assertEquals(CodeAccess.OFFLINE, record!!.settings.code)
        assertEquals(InternetAccess.OFF, record!!.settings.internet)
    }

    @Test fun loweringInternetFromAnySiteClosesOpenEgressAndWideningDoesNot() {
        startFrom(AgentMode.TRUSTED)
        writes.ask(AgentChange.SetInternet(InternetAccess.ALLOWED_SITES), ownerWho(fingerprints = true))
        assertEquals(0, egressCloseCount)
        startFrom(AgentMode.FULL_ACCESS)
        writes.ask(AgentChange.SetInternet(InternetAccess.ALLOWED_SITES), ownerWho(fingerprints = false))
        assertEquals(1, egressCloseCount)
        startFrom(AgentMode.AUTOPILOT)
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = false))
        assertEquals(1, egressCloseCount)
    }

    @Test fun theOwnerIsToldOnlyOnceTheChangeIsApplied() {
        startFrom(AgentMode.CAREFUL)
        val told = mutableListOf<String>()
        writes.ask(AgentChange.UseMode(AgentMode.AUTOPILOT), ownerWho(fingerprints = false)) { told += "applied" }
        assertEquals(emptyList(), told)
        writes.ask(AgentChange.UseMode(AgentMode.AUTOPILOT), ownerWho(fingerprints = true)) { told += "applied" }
        assertEquals(listOf("applied"), told)
    }
}

package app.receptor.broker

import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeChoice
import receptor.core.policy.RiskyAbilityId
import receptor.core.sandbox.SandboxPlan
import kotlin.test.Test
import kotlin.test.assertEquals

class OwnerPermissionSwitchWritesTest : OwnerPermissionWritesFixture() {
    private val turnCodeOn = AgentChange.SetCode(true)
    private val turnCodeOff = AgentChange.SetCode(false)

    @Test fun turningCodeOnShowsTheSheetThenAsksForTheFingerprintThenSetsUpTheSandbox() {
        startFrom(AgentMode.CAREFUL)
        writes.ask(turnCodeOn, ownerWho(fingerprints = true))
        assertEquals(listOf("run code sheet", "fingerprint", "setup offline1", "save", "single $turnCodeOn"), events)
        assertEquals(CodeAccess.OFFLINE to InternetAccess.OFF, record!!.settings.code to record!!.settings.internet)
    }

    @Test fun turningCodeOnWithNoFreeSlotShowsItsSheetWithNoWayToTurnItOn() {
        startFrom(AgentMode.CAREFUL)
        sandboxPlan = { SandboxPlan.Refuse(it) }
        writes.ask(turnCodeOn, ownerWho(fingerprints = true))
        assertEquals(listOf("run code sheet, no slot"), events)
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), record)
    }

    @Test fun turningCodeOnTwiceWhileItsSandboxIsSetUpSaysSo() {
        startFrom(AgentMode.CAREFUL)
        setupSucceeds = false
        writes.ask(turnCodeOn, ownerWho(fingerprints = true))
        writes.ask(turnCodeOn, ownerWho(fingerprints = true))
        assertEquals(listOf("run code sheet", "fingerprint", "setup offline1", "setup still running"), events)
    }

    @Test fun turningCodeOffAsksAboutTheFilesAndStopsTheSandboxWithoutAFingerprint() {
        startFrom(AgentMode.AUTOPILOT)
        hasSandbox = true
        writes.ask(turnCodeOff, ownerWho(fingerprints = false, keepsFiles = null))
        assertEquals(listOf("files sheet for $turnCodeOff"), events)
        assertEquals(AgentRecord.build(AgentMode.AUTOPILOT), record)
        events.clear()
        writes.ask(turnCodeOff, ownerWho(fingerprints = false, keepsFiles = true))
        assertEquals(listOf("files sheet for $turnCodeOff", "keep", "save", "single $turnCodeOff"), events)
        assertEquals(1, egressCloseCount)
    }

    @Test fun askingBeforeEveryStepStopsRunningCodeTheSameWay() {
        val change = AgentChange.SetAsksEveryStep(true)
        startFrom(AgentMode.TRUSTED)
        hasSandbox = true
        writes.ask(change, ownerWho(fingerprints = false))
        assertEquals(listOf("files sheet for $change", "keep", "save", "single $change"), events)
        assertEquals(CodeAccess.NONE, record!!.settings.code)
    }

    @Test fun stoppingCodeStillAsksForTheFingerprintWhenTheMoveGivesSomethingElse() {
        val cantAct = AgentRecord(ModeChoice.Custom, AgentMode.TRUSTED.settings.copy(canAct = false))
        val toCareful = AgentChange.UseMode(AgentMode.CAREFUL)
        record = cantAct
        hasSandbox = true
        writes.ask(toCareful, ownerWho(fingerprints = false))
        assertEquals(listOf("files sheet to careful", "fingerprint"), events)
        assertEquals(cantAct, record)
        events.clear()
        writes.ask(toCareful, ownerWho(fingerprints = true))
        assertEquals(listOf("files sheet to careful", "fingerprint", "keep", "save", "mode.set Claude: Custom to Careful"), events)
    }

    @Test fun aRiskyAbilityNeedsTheFingerprintToTurnOnAndNothingToTurnOff() {
        val on = AgentChange.SetRiskyAbility(RiskyAbilityId.SELF_APPROVE, true)
        val off = AgentChange.SetRiskyAbility(RiskyAbilityId.SELF_APPROVE, false)
        startFrom(AgentMode.CAREFUL)
        writes.ask(on, ownerWho(fingerprints = true))
        writes.ask(off, ownerWho(fingerprints = false))
        assertEquals(listOf("fingerprint", "save", "single $on", "save", "single $off"), events)
        assertEquals(emptySet(), record!!.settings.riskyAbilities)
    }
}

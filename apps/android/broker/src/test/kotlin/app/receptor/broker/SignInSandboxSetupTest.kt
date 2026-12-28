package app.receptor.broker

import app.receptor.broker.agents.OwnerConfirmation
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.sandbox.SandboxSetups
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentPlan
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.ModeMoveUp
import receptor.core.policy.ModeText
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SignInSandboxSetupTest : SignInFixture() {
    @Test fun aCodeModeStartsOnReadOnlyUsesItsSandboxAndThenSavesTheMode() {
        installed[SandboxSlot.OFFLINE1] = 10001
        signIn(AgentMode.TRUSTED)
        assertEquals(
            listOf("connected as Read only", "save"),
            events,
        )
        assertEquals(AgentRecord.build(AgentMode.TRUSTED), records[NEW])
        assertEquals(SandboxSlot.OFFLINE1, store.find(NEW)?.slot)
        assertNull(setups.findProgress(NEW))
    }

    @Test fun anOnlineModeUsesAnOnlineSandbox() {
        installed[SandboxSlot.ONLINE1] = 10001
        signIn(AgentMode.FULL_ACCESS)
        assertEquals(listOf("connected as Read only", "save"), events)
        assertEquals(SandboxSlot.ONLINE1, store.find(NEW)?.slot)
    }

    @Test fun autopilotUsesAnOfflineSandbox() {
        installed[SandboxSlot.OFFLINE1] = 10001
        signIn(AgentMode.AUTOPILOT)
        assertEquals(listOf("connected as Read only", "save"), events)
        assertEquals(SandboxSlot.OFFLINE1, store.find(NEW)?.slot)
    }

    @Test fun missingSandboxLeavesTheAgentOnReadOnly() {
        signIn(AgentMode.TRUSTED)
        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), records[NEW])
        assertNull(store.find(NEW))
        assertEquals(SandboxSetups.Progress.Failed(SandboxSetups.Failure.NO_SLOT), setups.findProgress(NEW))
    }

    @Test fun anInstalledFreeSlotIsUsedWithoutAnotherInstall() {
        installed[SandboxSlot.OFFLINE1] = 10001
        signIn(AgentMode.TRUSTED)
        assertEquals(listOf("connected as Read only", "save"), events)
        assertEquals(SandboxAssignment(SandboxSlot.OFFLINE1, 10001, "1"), store.find(NEW))
    }

    @Test fun withEveryOfflineSlotTakenTheAgentStaysOnReadOnlyAndNothingIsDownloaded() {
        SandboxSlot.entries.filter { SandboxAssignment.fits(it, CodeAccess.OFFLINE) }.forEach { slot ->
            installed[slot] = 10000 + slot.ordinal
            records[slot.key] = AgentRecord.build(AgentMode.TRUSTED)
            store.save(slot.key, SandboxAssignment(slot, 10000 + slot.ordinal, slot.key))
        }
        signIn(AgentMode.TRUSTED)
        assertEquals(listOf("connected as Read only", "no offline sandbox"), events)
        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), records[NEW])
        assertEquals(SandboxSetups.Progress.Failed(SandboxSetups.Failure.NO_SLOT), setups.findProgress(NEW))
    }

    @Test fun aModeWithoutCodeIsSavedAtOnceWithNoSandbox() {
        AgentMode.entries.filterNot { it.settings.code.runsCode }.forEach { mode ->
            events.clear()
            signIn(mode)
            assertEquals(listOf("connected as ${ModeText.toTitle(AgentRecord.build(mode).view)}"), events)
            assertEquals(AgentRecord.build(mode), records[NEW])
        }
        assertNull(store.find(NEW))
    }

    @Test fun signingInAsReadOnlyThenChoosingTrustedLaterTakesTheSameSetup() {
        installed[SandboxSlot.OFFLINE1] = 10001
        signIn(AgentMode.READ_ONLY)
        buildWrites().ask(AgentChange.UseMode(AgentMode.TRUSTED), object : OwnerConfirmation {
            override fun askFingerprint(then: () -> Unit) = then()
            override fun confirmProgramsStop(sandbox: SandboxPlan, then: () -> Unit) = then()
            override fun confirmMoveUp(target: ModeMoveUp.Target, plan: AgentPlan, sandbox: SandboxPlan, then: (() -> Unit)?) = requireNotNull(then).invoke()
            override fun confirmInternet(then: () -> Unit) = then()
            override fun chooseSandboxFiles(change: AgentChange, then: (keepsFiles: Boolean) -> Unit) = error("nothing to keep")
            override fun showNoSandbox(code: CodeAccess) = error("a slot is free")
            override fun showSetupStillRunning() = error("no setup runs")
        })
        assertEquals(listOf("connected as Read only", "save", "mode.set Claude: Read only to Trusted"), events)
    }

    @Test fun signInNoSlotCanBeRetriedOnceASlotFrees() {
        SandboxSlot.entries.filter { SandboxAssignment.fits(it, CodeAccess.OFFLINE) }.forEach { slot ->
            installed[slot] = 10000 + slot.ordinal
            records[slot.key] = AgentRecord.build(AgentMode.TRUSTED)
            store.save(slot.key, SandboxAssignment(slot, 10000 + slot.ordinal, slot.key))
        }
        OwnerPermissions.saveInitialAgent(NEW, AgentMode.TRUSTED, emptySet(), saveRecord = { id, record -> records[id] = record }, setAbility = { _, _, _ -> })
        moveToSignInMode(AgentMode.TRUSTED)
        assertEquals(SandboxSetups.Progress.Failed(SandboxSetups.Failure.NO_SLOT), setups.findProgress(NEW))

        val freed = SandboxSlot.OFFLINE1
        records.remove(freed.key)
        store.delete(freed.key)
        assertEquals(true, setups.retry(NEW))
        assertEquals(listOf("no offline sandbox", "save"), events)
        assertEquals(AgentRecord.build(AgentMode.TRUSTED), records[NEW])
        assertEquals(freed, store.find(NEW)?.slot)
        assertNull(setups.findProgress(NEW))
    }
}

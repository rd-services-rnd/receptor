package app.receptor.broker

import app.receptor.broker.agents.AgentSandboxSteps
import app.receptor.broker.agents.AgentWrite
import app.receptor.broker.agents.OwnerConfirmation
import app.receptor.broker.agents.OwnerPermissionWrites
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentPlan
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeMoveUp
import receptor.core.policy.ModeText
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot

abstract class OwnerPermissionWritesFixture {
    protected var record: AgentRecord? = AgentRecord.build(AgentMode.CAREFUL)
    protected var othersRunCode = false
    protected var everyCodeChangeStopsPrograms = false
    protected val events = mutableListOf<String>()
    protected var egressCloseCount = 0
    protected var afterWriteCount = 0
    protected var hasSandbox = false
    protected var sandboxPlan: (CodeAccess) -> SandboxPlan = { SandboxPlan.Reuse(SandboxSlot.entries.first { s -> SandboxAssignment.fits(s, it) }, filesFrom = null) }
    protected var setupSucceeds = true
    protected var retryPending = false
    protected val pendingSetups = mutableListOf<AgentWrite>()
    protected val sandbox = object : AgentSandboxSteps {
        override fun hasSandbox() = hasSandbox
        override fun isSetupRunning() = pendingSetups.isNotEmpty()
        override fun getPlan(code: CodeAccess) = sandboxPlan(code)
        override fun startSetup(plan: SandboxPlan.Ready, write: AgentWrite) {
            events += "setup ${plan.slot.key}"
            if (setupSucceeds) finishSetup(write) else pendingSetups += write
        }
        override fun cancelSetup() {
            if (pendingSetups.isNotEmpty()) events += "cancel setup"
            pendingSetups.clear()
            retryPending = false
        }
        override fun leave(keepsFiles: Boolean, write: AgentWrite): Boolean {
            events += if (keepsFiles) "keep" else "delete"
            if (!write.saveIfUnchanged()) return false
            write.onSaved()
            return true
        }
    }
    protected val writes = OwnerPermissionWrites(
        findRecord = { record },
        saveRecordIfUnchanged = { before, after ->
            val isUnchanged = record == before
            if (isUnchanged) {
                record = after
                events += "save"
            }
            isUnchanged
        },
        recordModeSet = { from, to -> events += "mode.set ${ModeText.toModeSetDetail("Claude", from, to)}" },
        recordSingle = { single, _ -> events += "single $single" },
        afterWrite = { afterWriteCount++ },
        stopsPrograms = { after ->
            val before = record!!.settings.code
            before.runsCode && before != after.settings.code && (everyCodeChangeStopsPrograms || !after.settings.code.runsCode && !othersRunCode)
        },
        sandbox = sandbox,
        closeEgress = { egressCloseCount++ },
    )

    protected fun ownerWho(fingerprints: Boolean, confirmsProgramsStop: Boolean = true, keepsFiles: Boolean? = true, confirmsMoveUp: Boolean = true) = object : OwnerConfirmation {
        override fun confirmMoveUp(target: ModeMoveUp.Target, plan: AgentPlan, sandbox: SandboxPlan, then: (() -> Unit)?) {
            val move = when (target) {
                is ModeMoveUp.Target.Mode -> "move up to ${target.mode.key}"
                ModeMoveUp.Target.RunCode -> "run code sheet"
            }
            events += if (then == null) "$move, no slot" else move
            if (confirmsMoveUp) then?.invoke()
        }

        override fun confirmInternet(then: () -> Unit) {
            events += "internet sheet"
            then()
        }

        override fun chooseSandboxFiles(change: AgentChange, then: (keepsFiles: Boolean) -> Unit) {
            events += if (change is AgentChange.UseMode) "files sheet to ${change.mode.key}" else "files sheet for $change"
            keepsFiles?.let(then)
        }

        override fun showNoSandbox(code: CodeAccess) {
            events += "no ${code.key} sandbox"
        }

        override fun showSetupStillRunning() {
            events += "setup still running"
        }

        override fun askFingerprint(then: () -> Unit) {
            events += "fingerprint"
            if (fingerprints) then()
        }

        override fun confirmProgramsStop(sandbox: SandboxPlan, then: () -> Unit) {
            val filesFrom = (sandbox as? SandboxPlan.Ready)?.filesFrom
            events += if (filesFrom != null) "shell-off, files from ${filesFrom.key}" else "shell-off"
            if (confirmsProgramsStop) then()
        }
    }

    protected fun startFrom(mode: AgentMode) {
        record = AgentRecord.build(mode)
        events.clear()
        egressCloseCount = 0
        afterWriteCount = 0
    }

    protected fun finishSetup(write: AgentWrite) {
        if (write.saveIfUnchanged()) write.onSaved()
    }
}

package app.receptor.broker.agents

import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentPlan
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.InternetAccess
import receptor.core.policy.ModeMoveUp
import receptor.core.policy.ModeView
import receptor.core.sandbox.SandboxPlan

fun interface FingerprintConfirmation {
    fun askFingerprint(then: () -> Unit)
}

interface OwnerConfirmation : FingerprintConfirmation {
    fun confirmProgramsStop(sandbox: SandboxPlan, then: () -> Unit)

    fun confirmMoveUp(target: ModeMoveUp.Target, plan: AgentPlan, sandbox: SandboxPlan, then: (() -> Unit)?)

    fun confirmInternet(then: () -> Unit)

    fun chooseSandboxFiles(change: AgentChange, then: (keepsFiles: Boolean) -> Unit)

    fun showNoSandbox(code: CodeAccess)

    fun showSetupStillRunning()
}

interface AgentSandboxSteps {
    fun hasSandbox(): Boolean

    fun isSetupRunning(): Boolean

    fun getPlan(code: CodeAccess): SandboxPlan

    fun startSetup(plan: SandboxPlan.Ready, write: AgentWrite)

    fun cancelSetup()

    fun leave(keepsFiles: Boolean, write: AgentWrite): Boolean
}

class OwnerPermissionWrites(
    private val findRecord: () -> AgentRecord?,
    private val saveRecordIfUnchanged: (before: AgentRecord, after: AgentRecord) -> Boolean,
    private val recordModeSet: (from: ModeView, to: ModeView) -> Unit,
    private val recordSingle: (AgentChange.Single, AgentPlan) -> Unit,
    private val afterWrite: () -> Unit,
    private val stopsPrograms: (after: AgentRecord) -> Boolean,
    private val sandbox: AgentSandboxSteps,
    private val closeEgress: () -> Unit = {},
    private val recordFailure: (String) -> Unit = {},
) {
    fun ask(change: AgentChange, owner: OwnerConfirmation, confirmInternet: Boolean = true, onApplied: () -> Unit = {}) {
        val before = findRecord() ?: return
        val plan = change.plan(before)
        if (!plan.isChange) return onApplied()
        val write = buildWrite(change, plan, Recording.OWNER_CHANGE, onApplied)
        fun applyWithFingerprintIfNeeded(apply: () -> Unit) = if (plan.needsFingerprint) owner.askFingerprint(apply) else apply()
        if (plan.stopsCode && sandbox.hasSandbox()) {
            return owner.chooseSandboxFiles(change) { keepsFiles ->
                applyWithFingerprintIfNeeded {
                    sandbox.cancelSetup()
                    sandbox.leave(keepsFiles, write)
                }
            }
        }
        val sandboxPlan = getSandboxPlan(plan)
        if (sandboxPlan != SandboxPlan.NotNeeded && sandbox.isSetupRunning()) return owner.showSetupStillRunning()
        val applyAfterFingerprint = { applyWithFingerprintIfNeeded { startSetupOrSave(sandboxPlan, write) } }
        val target = ModeMoveUp.findTarget(change, plan)
        if (target != null) {
            return owner.confirmMoveUp(target, plan, sandboxPlan, applyAfterFingerprint.takeUnless { sandboxPlan is SandboxPlan.Refuse })
        }
        if (sandboxPlan is SandboxPlan.Refuse) return owner.showNoSandbox(sandboxPlan.code)
        when {
            change == AgentChange.SetInternet(InternetAccess.ANY_SITE) ->
                if (confirmInternet) owner.confirmInternet(applyAfterFingerprint) else applyAfterFingerprint()
            stopsPrograms(plan.after) -> owner.confirmProgramsStop(sandboxPlan, applyAfterFingerprint)
            else -> applyAfterFingerprint()
        }
    }

    fun moveToSignInMode(mode: AgentMode, onNoSandbox: (CodeAccess, AgentWrite) -> Unit) {
        val planned = findPlannedWrite(AgentChange.UseMode(mode), Recording.DONE_BY_SIGN_IN) ?: return
        val sandboxPlan = getSandboxPlan(planned.plan)
        if (sandboxPlan is SandboxPlan.Refuse) return onNoSandbox(sandboxPlan.code, planned.write)
        startSetupOrSave(sandboxPlan, planned.write)
    }

    fun narrowKeepingFiles(mode: AgentMode) {
        repeat(NARROWING_ATTEMPTS) {
            sandbox.cancelSetup()
            val planned = findPlannedWrite(AgentChange.NarrowTo(mode), Recording.OWNER_CHANGE) ?: return
            val isSaved = if (sandbox.hasSandbox()) sandbox.leave(keepsFiles = true, planned.write) else applyWrite(planned.write)
            if (isSaved) return
        }
        recordFailure(NARROWING_LOST_EVENT)
    }

    private fun getSandboxPlan(plan: AgentPlan): SandboxPlan {
        val code = plan.after.settings.code
        return if (code.runsCode && code != plan.before.settings.code) sandbox.getPlan(code) else SandboxPlan.NotNeeded
    }

    private class PlannedWrite(val plan: AgentPlan, val write: AgentWrite)

    private enum class Recording { OWNER_CHANGE, DONE_BY_SIGN_IN }

    private fun findPlannedWrite(change: AgentChange, recording: Recording): PlannedWrite? {
        val before = findRecord() ?: return null
        val plan = change.plan(before)
        if (!plan.isChange) return null
        return PlannedWrite(plan, buildWrite(change, plan, recording, onApplied = {}))
    }

    private fun startSetupOrSave(sandboxPlan: SandboxPlan, write: AgentWrite) {
        if (sandboxPlan is SandboxPlan.Ready) sandbox.startSetup(sandboxPlan, write) else saveNow(write)
    }

    private fun buildWrite(change: AgentChange, plan: AgentPlan, recording: Recording, onApplied: () -> Unit) = AgentWrite(
        saveIfUnchanged = { saveRecordIfUnchanged(plan.before, plan.after) },
        onSaved = {
            if (plan.after.settings.internet.isLowerThan(plan.before.settings.internet)) closeEgress()
            when (recording) {
                Recording.OWNER_CHANGE -> record(change, plan)
                Recording.DONE_BY_SIGN_IN -> Unit
            }
            afterWrite()
            onApplied()
        },
    )

    private fun saveNow(write: AgentWrite) {
        sandbox.cancelSetup()
        applyWrite(write)
    }

    private fun applyWrite(write: AgentWrite): Boolean {
        if (!write.saveIfUnchanged()) return false
        write.onSaved()
        return true
    }

    private fun record(change: AgentChange, plan: AgentPlan) = when (change) {
        is AgentChange.Single -> recordSingle(change, plan)
        is AgentChange.UseMode, is AgentChange.NarrowTo -> recordModeSet(plan.before.view, plan.after.view)
    }

    companion object {
        const val NARROWING_ATTEMPTS = 2
        const val NARROWING_LOST_EVENT = "Narrowing an agent lost its save to newer writes"
    }
}

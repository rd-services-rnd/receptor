package app.receptor.broker

import app.receptor.broker.agents.AgentSandboxSteps
import app.receptor.broker.agents.AgentWrite
import app.receptor.broker.agents.OwnerPermissionWrites
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.sandbox.SandboxSetups
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.ModeText
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot

abstract class SignInFixture {
    protected val records = linkedMapOf<String, AgentRecord>()
    protected val installed = mutableMapOf<SandboxSlot, Int>()
    protected val store = MemorySandboxStore()
    private var nextId = 0
    protected val assignments = SandboxAssignments(
        { records.mapValues { it.value.settings.code } }, store, { installed.toMap() }, { (++nextId).toString() }, { _, _ -> }, {},
    )
    protected val events = mutableListOf<String>()
    protected var moveFiles: (SandboxAssignment, SandboxAssignment) -> Boolean = { _, _ -> error("a new agent has no files to move") }
    private val steps = object : SandboxSetups.Steps {
        override suspend fun moveFiles(from: SandboxAssignment, to: SandboxAssignment): Boolean = moveFiles.invoke(from, to)
    }
    protected val setups = SandboxSetups(CoroutineScope(Dispatchers.Unconfined), assignments, steps, {}, { events += "failure" })

    protected fun signIn(mode: AgentMode) {
        OwnerPermissions.saveInitialAgent(NEW, mode, emptySet(), saveRecord = { id, record -> records[id] = record }, setAbility = { _, _, _ -> })
        events += "connected as ${ModeText.toTitle(records.getValue(NEW).view)}"
        moveToSignInMode(mode)
    }

    protected fun moveToSignInMode(mode: AgentMode) {
        buildWrites().moveToSignInMode(mode) { code, write ->
            events += "no ${code.key} sandbox"
            setups.showNoSlot(NEW, code, write)
        }
    }

    protected fun buildWrites() = OwnerPermissionWrites(
        findRecord = { records[NEW] },
        saveRecordIfUnchanged = { before, after ->
            val isUnchanged = records[NEW] == before
            if (isUnchanged) {
                records[NEW] = after
                events += "save"
            }
            isUnchanged
        },
        recordModeSet = { from, to -> events += "mode.set ${ModeText.toModeSetDetail("Claude", from, to)}" },
        recordSingle = { _, _ -> error("sign-in makes no single change") },
        afterWrite = {},
        stopsPrograms = { false },
        sandbox = object : AgentSandboxSteps {
            override fun hasSandbox() = assignments.findOwn(NEW) != null
            override fun isSetupRunning() = setups.isRunning(NEW)
            override fun getPlan(code: CodeAccess) = assignments.getPlan(NEW, code)
            override fun startSetup(plan: SandboxPlan.Ready, write: AgentWrite) {
                setups.start(NEW, plan, write)
            }
            override fun cancelSetup() = setups.cancel(NEW)
            override fun leave(keepsFiles: Boolean, write: AgentWrite) = error("sign-in never moves an agent down")
        },
    )

    protected companion object {
        const val NEW = "new"
    }
}

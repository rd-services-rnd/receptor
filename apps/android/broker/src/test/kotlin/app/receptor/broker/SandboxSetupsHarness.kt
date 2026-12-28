package app.receptor.broker

import app.receptor.broker.agents.AgentWrite
import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.sandbox.SandboxSetups
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot

abstract class SandboxSetupsHarness {
    protected val modes = linkedMapOf("first" to CodeAccess.NONE, "second" to CodeAccess.NONE, "third" to CodeAccess.NONE)
    protected val installed = mutableMapOf<SandboxSlot, Int>()
    protected val store = MemorySandboxStore()
    protected var nextId = 0
    protected val assignments = SandboxAssignments({ modes.toMap() }, store, { installed.toMap() }, { (++nextId).toString() }, { _, _ -> }, {})
    protected val events = mutableListOf<String>()
    protected var movesFiles = true
    private val steps = object : SandboxSetups.Steps {
        override suspend fun moveFiles(from: SandboxAssignment, to: SandboxAssignment): Boolean {
            events += "move ${from.slot.key} to ${to.slot.key}"
            return movesFiles
        }
    }
    protected val setups = SandboxSetups(CoroutineScope(Dispatchers.Unconfined), assignments, steps, {}, { events += "failure" })

    protected fun startTrusted(connectionId: String = "first"): Boolean {
        val plan = assignments.getPlan(connectionId, CodeAccess.OFFLINE) as SandboxPlan.Ready
        return setups.start(connectionId, plan, buildWrite(connectionId, CodeAccess.OFFLINE))
    }

    protected fun buildFirstWrite(code: CodeAccess, isSaved: Boolean = true) = buildWrite("first", code, isSaved)

    protected fun buildWrite(connectionId: String, code: CodeAccess, isSaved: Boolean = true) = AgentWrite(
        saveIfUnchanged = {
            if (isSaved) modes[connectionId] = code
            isSaved
        },
        onSaved = { events += "save" },
    )
}

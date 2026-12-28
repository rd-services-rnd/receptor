package app.receptor.broker

import app.receptor.broker.agents.AgentSandboxSteps
import app.receptor.broker.agents.AgentWrite
import app.receptor.broker.agents.OwnerPermissionWrites
import app.receptor.broker.sandbox.SandboxAssignments
import app.receptor.broker.sandbox.SandboxLeaving
import receptor.core.auth.Connection
import receptor.core.cli.Outbound
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.CodeAccess
import receptor.core.policy.ModeText
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot

class NarrowingRig(startRecords: Map<String, AgentRecord>, installed: Map<SandboxSlot, Int>) {
    val records = LinkedHashMap(startRecords)
    val connections = startRecords.keys.map { Connection(it, "client", "Agent $it", "https://example.com/", "grant", 1, 1) }
    val store = MemorySandboxStore()
    val stops = mutableListOf<SandboxAssignment>()
    val audit = mutableListOf<String>()
    val egressCloses = mutableListOf<String>()
    val cancels = mutableListOf<String>()
    val runningSetups = linkedSetOf<String>()
    var afterWrites = 0
        private set
    var onSaveAttempt: (connectionId: String) -> Unit = {}

    private var nextId = 0
    val assignments = SandboxAssignments(
        { records.mapValues { it.value.settings.code } }, store, { installed }, { (++nextId).toString() }, { sandbox, _ -> stops += sandbox }, {},
    )

    fun giveCurrentSandboxes() = records.keys.forEach { assignments.findOrAssign(it) }

    fun keepSandbox(connectionId: String, assignment: SandboxAssignment) = store.keep(connectionId, assignment)

    fun startSetups() = runningSetups.addAll(records.keys)

    fun narrowEach(connections: Collection<Connection>, mode: AgentMode) = connections.forEach { narrow(it, mode) }

    fun narrow(connection: Connection, mode: AgentMode) = OwnerPermissionWrites(
        findRecord = { records[connection.id] },
        saveRecordIfUnchanged = { before, after ->
            onSaveAttempt(connection.id)
            val isUnchanged = records[connection.id] == before
            if (isUnchanged) records[connection.id] = after
            isUnchanged
        },
        recordModeSet = { from, to -> audit += ModeText.toModeSetDetail(connection.name, from, to) },
        recordSingle = { _, _ -> error("narrowing records only the mode") },
        afterWrite = ::applyModes,
        stopsPrograms = { error("narrowing never asks to confirm the programs stop") },
        sandbox = object : AgentSandboxSteps {
            override fun hasSandbox() = assignments.findOwn(connection.id) != null
            override fun isSetupRunning() = error("narrowing never waits for a setup")
            override fun getPlan(code: CodeAccess) = error("narrowing needs no sandbox plan")
            override fun startSetup(plan: SandboxPlan.Ready, write: AgentWrite) = error("narrowing starts no setup")
            override fun cancelSetup() = cancelSetup(connection.id)
            override fun leave(keepsFiles: Boolean, write: AgentWrite) =
                SandboxLeaving(assignments) { _, _ -> error("narrowing keeps the files") }.leave(connection.id, keepsFiles, write)
        },
        closeEgress = { egressCloses += connection.id },
    ).narrowKeepingFiles(mode)

    fun describeAccess(connectionId: String): String {
        val record = records.getValue(connectionId)
        val settings = record.settings
        val asking = if (settings.asking == Outbound.entries.toSet()) "everything" else settings.asking.joinToString(" and ") { it.key }.ifEmpty { "nothing" }
        return listOfNotNull(
            "${ModeText.toTitle(record.view)} stored as ${record.choice.key}",
            "acts".takeIf { settings.canAct },
            "any app".takeIf { settings.canUseAnyApp },
            "asks every step".takeIf { settings.asksEveryStep },
            "asks before $asking",
            "asks after reading".takeIf { settings.asksAfterReading },
            "code ${settings.code.key}",
            "internet ${settings.internet.key}",
            settings.riskyAbilities.takeIf { it.isNotEmpty() }?.joinToString(prefix = "risky ") { it.key },
        ).joinToString(", ")
    }

    fun describeSandboxes(): String = listOf(
        "current" to records.keys.mapNotNull { id -> store.find(id)?.let { "$id ${describe(it)}" } },
        "kept" to records.keys.mapNotNull { id -> store.findKept(id)?.let { "$id ${describe(it)}" } },
        "stopping" to SandboxSlot.entries.mapNotNull { store.findStop(it)?.let(::describe) },
        "stopped" to stops.map(::describe),
    ).joinToString("; ") { (state, sandboxes) -> "$state ${sandboxes.joinToString().ifEmpty { "none" }}" }

    private fun cancelSetup(connectionId: String) {
        cancels += connectionId
        runningSetups.remove(connectionId)
    }

    private fun applyModes() {
        assignments.applyModes()
        afterWrites++
    }

    private fun describe(assignment: SandboxAssignment) = "${assignment.slot.key}#${assignment.id}@${assignment.uid}"
}

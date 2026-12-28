package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import receptor.core.cli.CommandFailure
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxFull
import receptor.core.sandbox.SandboxUsage
import receptor.core.sandbox.SandboxUsageRead
import java.util.concurrent.ConcurrentHashMap

class SandboxUsages(private val app: BrokerApp) {
    private class Read(val usage: SandboxUsage, val atMs: Long)

    private val reads = ConcurrentHashMap<String, Read>()

    fun findLast(connectionId: String): SandboxUsage? = app.sandboxStore.find(connectionId)?.let { reads[it.id]?.usage }

    suspend fun read(connectionId: String): SandboxUsage? =
        app.sandboxStore.find(connectionId)?.let { read(it, useLastOnFailure = true) }

    internal suspend fun read(assignment: SandboxAssignment, useLastOnFailure: Boolean): SandboxUsage? {
        val read = readAnswer(assignment)
        return if (useLastOnFailure) read.lastKnownUsage else (read as? SandboxUsageRead.Answered)?.usage
    }

    private suspend fun readAnswer(assignment: SandboxAssignment): SandboxUsageRead {
        val last = reads[assignment.id]
        if (last != null && app.clock.now() - last.atMs < FRESH_MS) return SandboxUsageRead.Answered(last.usage)
        val answer = app.shell.sandbox.readSandboxUsage(assignment)
        if (answer != null) {
            reads[assignment.id] = Read(answer, app.clock.now())
            app.changed()
        }
        return SandboxUsageRead.build(last?.usage, answer)
    }

    suspend fun readFullRefusal(connectionGrant: String): CommandFailure? {
        val connection = app.auth.connectionForGrant(connectionGrant) ?: return null
        val code = OwnerPermissions.findAgent(app, connection.id)?.settings?.code ?: return null
        if (!code.runsCode || app.agentPauses.isPaused(connection.id)) return null
        val assignment = app.sandboxStore.find(connection.id) ?: return null
        return SandboxFull.findRefusal(app.prefs.getSandboxLimit(connection.id), readAnswer(assignment), app.prefs.ownerName)
    }

    private companion object {
        const val FRESH_MS = 5_000L
    }
}

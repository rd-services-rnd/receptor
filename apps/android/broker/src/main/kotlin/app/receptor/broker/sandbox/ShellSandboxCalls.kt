package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxUsage

class ShellSandboxCalls(private val app: BrokerApp) {
    fun deleteFrontHome(connectionId: String) = app.connectionHost.deleteFrontHome(connectionId)

    fun closeEgress(assignment: SandboxAssignment) = app.codeEgress.close(assignment)

    fun stopSandbox(assignment: SandboxAssignment, onResult: (Boolean) -> Unit) {
        app.codeEgress.close(assignment)
        app.codeSandboxes.stop(assignment, onResult)
    }

    suspend fun readSandboxUsage(assignment: SandboxAssignment): SandboxUsage? = try {
        withTimeout(USAGE_TIMEOUT_MS) { app.codeSandboxes.readUsage(assignment) }
    } catch (e: TimeoutCancellationException) {
        BrokerLog.recordFailure("Sandbox usage was not answered in time")
        null
    }

    private companion object {
        const val USAGE_TIMEOUT_MS = 10_000L
    }
}

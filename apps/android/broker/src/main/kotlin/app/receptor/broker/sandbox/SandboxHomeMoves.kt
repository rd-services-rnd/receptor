package app.receptor.broker.sandbox

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.FailureRecorder
import receptor.core.sandbox.SandboxAssignment

class SandboxHomeMoves(
    private val scope: CoroutineScope,
    private val canMove: (from: SandboxAssignment, to: SandboxAssignment) -> Boolean,
    private val copyHome: suspend (from: SandboxAssignment, to: SandboxAssignment) -> Boolean,
    private val recordFailure: FailureRecorder,
    private val timeoutMs: Long = TIMEOUT_MS,
) {
    suspend fun move(from: SandboxAssignment, to: SandboxAssignment): Boolean {
        if (!canMove(from, to)) return false
        val copied = scope.async(Dispatchers.IO) { copyHome(from, to) }
        return withTimeoutOrNull(timeoutMs) { copied.await() }
            ?: false.also { recordFailure("Sandbox home move did not report back") }
    }

    private companion object {
        const val TIMEOUT_MS = 30 * 60_000L
    }
}

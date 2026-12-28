package app.receptor.broker.sandbox

import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxRun
import receptor.server.mcp.SandboxStream
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class CodeRuns {
    private val active = ConcurrentHashMap.newKeySet<Run>()

    private inner class Run(val assignment: SandboxAssignment, val isCurrent: () -> Boolean, val attach: Closeable) : Closeable {
        val closed = AtomicBoolean()
        val stream = AtomicReference<SandboxStream?>()

        override fun close() {
            active.remove(this)
            if (closed.compareAndSet(false, true)) attach.close()
            stream.getAndSet(null)?.close()
        }
    }

    suspend fun start(
        assignment: SandboxAssignment,
        run: SandboxRun,
        usesProxy: Boolean,
        isCurrent: () -> Boolean,
        attach: Closeable,
        launch: suspend (String) -> SandboxStream?,
    ): SandboxStream? {
        val pending = Run(assignment, isCurrent, attach)
        active.add(pending)
        var handedOver = false
        try {
            if (pending.closed.get() || !isCurrent()) return null
            val request = CodeRunRequest(run.cmd, run.cwd, run.timeoutMs, run.background, run.trigger, usesProxy)
            val stream = launch(request.toJson()) ?: return null
            pending.stream.set(stream)
            if (pending.closed.get() || !isCurrent()) return null
            handedOver = true
            return SandboxStream(stream.frames, stream.holds, pending::close)
        } finally {
            if (!handedOver) pending.close()
        }
    }

    fun closeWhere(matches: (SandboxAssignment) -> Boolean) = active.filter { matches(it.assignment) }.forEach { it.close() }

    fun closeObsolete() = active.filterNot { it.isCurrent() }.forEach { it.close() }
}

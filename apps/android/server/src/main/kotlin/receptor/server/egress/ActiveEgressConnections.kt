package receptor.server.egress

import kotlinx.coroutines.Job
import receptor.core.sandbox.SandboxSlot
import java.net.Socket

internal class ActiveEgressConnections(private val recordFailure: (String) -> Unit) {
    private val lock = Any()
    private var revoked = false
    private val entries = mutableSetOf<Entry>()

    class Entry internal constructor(
        val slot: SandboxSlot,
        private val client: EgressClientConnection,
        private val recordFailure: (String) -> Unit,
    ) {
        private val stateLock = Any()
        private var assignment: String? = null
        private var upstream: Socket? = null
        private var pendingAsk: Job? = null
        private var closed = false

        val isClosed: Boolean get() = synchronized(stateLock) { closed }

        fun bindAssignment(assignmentId: String?): Boolean = synchronized(stateLock) {
            assignment = assignmentId
            !closed
        }

        fun setPendingAsk(job: Job?): Boolean {
            val cancelNow = synchronized(stateLock) {
                if (closed) {
                    pendingAsk = null
                    job != null
                } else {
                    pendingAsk = job
                    false
                }
            }
            if (cancelNow) job?.cancel()
            return !cancelNow
        }

        fun attachUpstream(socket: Socket): Boolean {
            val reject = synchronized(stateLock) {
                if (closed) true else {
                    upstream = socket
                    false
                }
            }
            if (reject) runCatching { socket.close() }.onFailure { recordFailure("Egress upstream close failed") }
            return !reject
        }

        fun matches(targetSlot: SandboxSlot, targetAssignment: String): Boolean = synchronized(stateLock) {
            slot == targetSlot && (assignment == null || assignment == targetAssignment)
        }

        fun closeNow() {
            val toCloseUpstream: Socket?
            val toCancelAsk: Job?
            val shouldClose: Boolean
            synchronized(stateLock) {
                shouldClose = !closed
                closed = true
                toCloseUpstream = upstream
                upstream = null
                toCancelAsk = pendingAsk
                pendingAsk = null
            }
            if (!shouldClose) return
            toCancelAsk?.cancel()
            runCatching { client.abort() }.onFailure { recordFailure("Egress client close failed") }
            toCloseUpstream?.let { socket ->
                runCatching { socket.close() }.onFailure { recordFailure("Egress upstream close failed") }
            }
        }
    }

    fun register(slot: SandboxSlot, client: EgressClientConnection): Entry {
        val entry = Entry(slot, client, recordFailure)
        val accepted = synchronized(lock) { !revoked && entries.add(entry) }
        if (!accepted) entry.closeNow()
        return entry
    }

    fun unregister(entry: Entry) {
        synchronized(lock) { entries -= entry }
    }

    fun close(slot: SandboxSlot, assignment: String) {
        val matching = synchronized(lock) { entries.filter { it.matches(slot, assignment) } }
        matching.forEach { it.closeNow() }
    }

    fun revoke() {
        synchronized(lock) { revoked = true }
        closeAll()
    }

    fun closeAll() {
        val snapshot = synchronized(lock) { entries.toList() }
        snapshot.forEach { it.closeNow() }
    }
}

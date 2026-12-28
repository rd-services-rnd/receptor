package receptor.server.egress

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.audit.NetBlockedDetail
import receptor.core.audit.NetReachedDetail
import receptor.core.audit.NetReachedHost
import receptor.core.net.EgressBlockReason
import receptor.core.net.SitePattern
import receptor.core.prefs.OwnerName
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.EgressReportPayload

class EgressTracker(
    private val client: EgressPolicyClient,
    private val recordFailure: (String) -> Unit,
    private val backgroundFlushIntervalMs: Long = BACKGROUND_FLUSH_INTERVAL_MS,
) {
    private val lock = Any()
    private val foregroundBuckets = mutableMapOf<SandboxSlot, ArrayDeque<RunBucket>>()
    private val backgroundBuckets = mutableMapOf<SandboxSlot, ArrayDeque<RunBucket>>()

    class Handle internal constructor(
        private val tracker: EgressTracker,
        private val bucket: RunBucket,
        private val isBackground: Boolean,
        private val periodicFlush: Job?,
    ) {
        suspend fun finishAndReport(): List<String> {
            periodicFlush?.cancel()
            tracker.detach(bucket, isBackground)
            val snapshot = bucket.drain()
            tracker.sendReport(bucket.slot, snapshot)
            return snapshot.formatFooters()
        }
    }

    data class ActiveCall(val command: String, val callId: String?)

    fun beginRun(slot: SandboxSlot, command: String, callId: String? = null): Handle {
        val bucket = RunBucket(slot, command, callId)
        synchronized(lock) {
            foregroundBuckets.getOrPut(slot) { ArrayDeque() }.addLast(bucket)
        }
        return Handle(this, bucket, isBackground = false, periodicFlush = null)
    }

    fun beginBackground(slot: SandboxSlot, command: String, scope: CoroutineScope, callId: String? = null): Handle {
        val bucket = RunBucket(slot, command, callId)
        synchronized(lock) {
            backgroundBuckets.getOrPut(slot) { ArrayDeque() }.addLast(bucket)
        }
        val flushJob = scope.launch {
            while (isActive) {
                delay(backgroundFlushIntervalMs)
                val snapshot = bucket.drain()
                sendReport(slot, snapshot)
            }
        }
        return Handle(this, bucket, isBackground = true, periodicFlush = flushJob)
    }

    fun currentCall(slot: SandboxSlot): ActiveCall? = synchronized(lock) {
        findOnlyActiveBucketLocked(slot)?.let { ActiveCall(it.command, it.callId) }
    }

    fun currentCommand(slot: SandboxSlot): String? = currentCall(slot)?.command

    suspend fun recordReached(slot: SandboxSlot, assignment: String?, host: String, upBytes: Long, downBytes: Long) {
        if (assignment.isNullOrBlank()) return
        val (isInRun, full) = synchronized(lock) {
            val bucket = findOnlyActiveBucketLocked(slot)
            (bucket != null) to bucket?.addReachedAndTakeWhenFull(assignment, host, upBytes, downBytes)
        }
        if (isInRun) {
            full?.let { sendReport(slot, it) }
            return
        }
        sendReport(
            slot,
            Snapshot(
                assignment = assignment,
                command = null,
                reached = listOf(NetReachedHost(host, upBytes, downBytes)),
                blocked = emptyList(),
            ),
        )
    }

    suspend fun recordBlocked(
        slot: SandboxSlot,
        assignment: String?,
        host: String,
        port: Int,
        reason: EgressBlockReason,
        owner: String,
    ) {
        synchronized(lock) {
            val bucket = findOnlyActiveBucketLocked(slot)
            if (bucket != null) {
                bucket.addBlocked(assignment, host, port, reason, owner)
                return
            }
        }
        if (assignment.isNullOrBlank()) return
        val detail = NetBlockedDetail.build(host, port, reason, tries = 1)
        sendReport(
            slot,
            Snapshot(
                assignment = assignment,
                command = null,
                reached = emptyList(),
                blocked = listOf(BlockedSnapshot(detail, owner)),
            ),
        )
    }

    private fun findOnlyActiveBucketLocked(slot: SandboxSlot): RunBucket? {
        val foreground = foregroundBuckets[slot]
        val background = backgroundBuckets[slot]
        if ((foreground?.size ?: 0) + (background?.size ?: 0) != 1) return null
        return foreground?.singleOrNull() ?: background?.singleOrNull()
    }

    private fun detach(bucket: RunBucket, isBackground: Boolean) {
        synchronized(lock) {
            val map = if (isBackground) backgroundBuckets else foregroundBuckets
            val deque = map[bucket.slot] ?: return
            deque.remove(bucket)
            if (deque.isEmpty()) map.remove(bucket.slot)
        }
    }

    private suspend fun sendReport(slot: SandboxSlot, snapshot: Snapshot) {
        val assignment = snapshot.assignment ?: return
        if (snapshot.reached.isEmpty() && snapshot.blocked.isEmpty()) return
        val payload = EgressReportPayload(
            slot = slot.key,
            assignment = assignment,
            command = snapshot.command,
            reached = snapshot.reached,
            blocked = snapshot.blocked.map { it.detail },
        )
        withContext(NonCancellable) {
            try {
                client.report(payload)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recordFailure("Egress audit report failed")
            }
        }
    }

    internal class RunBucket(val slot: SandboxSlot, val command: String, val callId: String? = null) {
        private var assignment: String? = null
        private val reached = LinkedHashMap<String, ReachedEntry>()
        private val blocked = LinkedHashMap<BlockedKey, BlockedEntry>()

        @Synchronized
        fun addReachedAndTakeWhenFull(assignmentId: String, host: String, upBytes: Long, downBytes: Long): Snapshot? {
            assignment = assignmentId
            val existing = reached[host]
            if (existing != null) {
                existing.up += upBytes.coerceAtLeast(0L)
                existing.down += downBytes.coerceAtLeast(0L)
                return null
            }
            val full = if (reached.size >= NetReachedDetail.MAX_HOSTS) Snapshot(assignment, command, takeReached(), emptyList()) else null
            reached[host] = ReachedEntry(upBytes.coerceAtLeast(0L), downBytes.coerceAtLeast(0L))
            return full
        }

        private fun takeReached(): List<NetReachedHost> =
            reached.map { (host, entry) -> NetReachedHost(host, entry.up, entry.down) }.also { reached.clear() }

        @Synchronized
        fun addBlocked(assignmentId: String?, host: String, port: Int, reason: EgressBlockReason, owner: String) {
            if (!assignmentId.isNullOrBlank()) assignment = assignmentId
            val key = BlockedKey(host, port)
            val existing = blocked[key]
            if (existing != null) {
                existing.tries++
                existing.reason = reason
                if (owner.isNotBlank()) existing.owner = owner
            } else if (blocked.size < NetReachedDetail.MAX_HOSTS) {
                blocked[key] = BlockedEntry(host, port, reason, tries = 1, owner = owner.ifBlank { OwnerName.DEFAULT })
            }
        }

        @Synchronized
        fun drain(): Snapshot {
            val blockedList = blocked.values.map { entry ->
                BlockedSnapshot(
                    detail = NetBlockedDetail.build(entry.host, entry.port, entry.reason, entry.tries, command),
                    owner = entry.owner,
                )
            }
            blocked.clear()
            return Snapshot(assignment, command, takeReached(), blockedList)
        }
    }

    private class ReachedEntry(var up: Long, var down: Long)

    private data class BlockedKey(val host: String, val port: Int)

    private class BlockedEntry(
        val host: String,
        val port: Int,
        var reason: EgressBlockReason,
        var tries: Int,
        var owner: String,
    )

    internal class BlockedSnapshot(val detail: NetBlockedDetail, val owner: String)

    internal class Snapshot(
        val assignment: String?,
        val command: String?,
        val reached: List<NetReachedHost>,
        val blocked: List<BlockedSnapshot>,
    ) {
        fun formatFooters(): List<String> = blocked.take(MAX_FOOTER_LINES).map { item ->
            val target = SitePattern.forTarget(item.detail.host, item.detail.port)?.canonical ?: item.detail.host
            val owner = item.owner.ifBlank { OwnerName.DEFAULT }
            val reasonText = when (item.detail.parsedReason) {
                EgressBlockReason.ON_BLOCKED_LIST -> "on $owner's blocked sites"
                EgressBlockReason.DECLINED -> "$owner declined"
                EgressBlockReason.NO_ANSWER -> "$owner didn't answer"
                EgressBlockReason.PAUSED -> "Receptor is paused"
                EgressBlockReason.INTERNET_OFF -> "internet is off for this agent"
                EgressBlockReason.SNI_MISMATCH, EgressBlockReason.HOST_MISMATCH -> "name didn't match the connection"
                EgressBlockReason.DISALLOWED_ADDRESS -> "address isn't allowed"
                EgressBlockReason.INVALID_TARGET -> "invalid address"
                EgressBlockReason.NOT_ALLOWED, null -> "not on $owner's allowed sites"
            }
            val triesSuffix = if (item.detail.tries > 1) " (${item.detail.tries} tries)" else ""
            "[receptor: blocked $target: $reasonText$triesSuffix]"
        }
    }

    companion object {
        const val BACKGROUND_FLUSH_INTERVAL_MS = 15L * 60_000L
        private const val MAX_FOOTER_LINES = 5
    }
}

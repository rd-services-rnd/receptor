package receptor.core.audit

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.sha256Hex

@Serializable
data class AuditEntry(
    val seq: Long,
    val ts: Long,
    val actor: String,
    val action: String,
    val detail: String,
    val outcome: String,
    val prev: String,
    val hash: String,
) {
    companion object {
        const val GENESIS = "0000000000000000000000000000000000000000000000000000000000000000"

        fun hashOf(seq: Long, ts: Long, actor: String, action: String, detail: String, outcome: String, prev: String): String {
            val fields = listOf(seq.toString(), ts.toString(), actor, action, detail, outcome, prev)
            return sha256Hex(ReceptorJson.encodeToString(ListSerializer(String.serializer()), fields))
        }
    }
}

interface AuditStore {
    fun last(): AuditEntry?
    fun append(entry: AuditEntry)

    fun recent(limit: Int, actor: String? = null): List<AuditEntry>

    fun forEachInOrder(block: (AuditEntry) -> Unit)

    fun first(): AuditEntry?

    fun listNewestBefore(cursor: ActivityCursor, limit: Int): List<AuditEntry>

    fun listWithActions(actions: Set<String>): List<AuditEntry>

    fun listWithActionsSince(actions: Set<String>, sinceMs: Long): List<AuditEntry>
}

class AuditLog(private val store: AuditStore, private val clock: Clock) {

    data class Verification(val ok: Boolean, val entries: Long, val firstBadSeq: Long?)

    fun record(actor: String, action: AuditAction, detail: String, outcome: String = "ok"): AuditEntry =
        append(actor, action.key, detail, outcome)

    fun recordFromRuntime(actor: String, tool: String, detail: String, outcome: String): AuditEntry =
        append(actor, AuditAction.buildFromRuntime(tool), forActivity(tool, detail), outcome)

    private fun forActivity(tool: String, detail: String): String {
        if (tool != receptor.core.mcp.ToolName.EXEC.key) return detail
        val parsed = ReceptorJson.parseToJsonElement(detail) as? JsonObject ?: return detail
        val command = (parsed[ExecAuditDetail.COMMAND] as? JsonPrimitive)?.content ?: return detail
        val safe = ExecAuditDetail.forActivity(command)
        if (safe == command && detail.length <= MAX_DETAIL) return detail
        val masked = JsonObject(parsed + (ExecAuditDetail.COMMAND to JsonPrimitive(safe)))
        return ExecDetailShortener.toFit(masked, safe, MAX_DETAIL).toString()
    }

    @Synchronized
    private fun append(actor: String, action: String, detail: String, outcome: String): AuditEntry {
        val last = store.last()
        val seq = (last?.seq ?: 0) + 1
        val prev = last?.hash ?: AuditEntry.GENESIS
        val ts = clock.now()
        val clipped = if (detail.length > MAX_DETAIL) detail.take(MAX_DETAIL) + "…" else detail
        val entry = AuditEntry(seq, ts, actor, action, clipped, outcome, prev,
            AuditEntry.hashOf(seq, ts, actor, action, clipped, outcome, prev))
        store.append(entry)
        return entry
    }

    fun recent(limit: Int, actor: String? = null) = store.recent(limit, actor)

    fun listNewestBefore(cursor: ActivityCursor, limit: Int) = store.listNewestBefore(cursor, limit)

    fun listWithActions(actions: Set<String>) = store.listWithActions(actions)

    fun listWithActionsSince(actions: Set<String>, sinceMs: Long) = store.listWithActionsSince(actions, sinceMs)

    fun isFromGenesis(): Boolean = store.first()?.let { it.seq == 1L && it.prev == AuditEntry.GENESIS } ?: true

    @Synchronized
    fun verify(): Verification {
        var prev = AuditEntry.GENESIS
        var expectedSeq = 1L
        var count = 0L
        var bad: Long? = null
        store.forEachInOrder { e ->
            if (bad != null) return@forEachInOrder
            count++
            val hash = AuditEntry.hashOf(e.seq, e.ts, e.actor, e.action, e.detail, e.outcome, e.prev)
            if (e.seq != expectedSeq || e.prev != prev || e.hash != hash) bad = e.seq
            prev = e.hash
            expectedSeq = e.seq + 1
        }
        return Verification(bad == null, count, bad)
    }

    companion object {
        const val MAX_DETAIL = 2000
    }
}

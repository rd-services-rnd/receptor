package receptor.core.changes

import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import receptor.core.Exit
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Description
import receptor.core.cli.Outbound
import receptor.core.cli.Tier
import receptor.core.cli.UsageException

abstract class ItemChangeCommand(private val audit: () -> AuditLog, private val action: AuditAction) : Command() {
    final override val name = action.key.replace('.', ' ')
    final override val tier = Tier.OUTBOUND

    final override fun outbound(call: Call) = Outbound.CHANGES

    protected abstract fun prepare(call: Call): PreparedChange

    protected open fun findActivityItem(id: Long): ActivityItem? = null

    final override fun findRefusalBeforeAsking(call: Call): CommandFailure? = try {
        call.preparedChange = prepare(call)
        null
    } catch (failure: CommandFailure) {
        failure
    }

    final override fun findApprovedState(call: Call): String? = call.preparedChange?.approvedState

    final override fun describe(call: Call): Description? = call.preparedChange?.description

    final override fun recordRefusal(call: Call, failure: CommandFailure) {
        audit().record(call.caller.connectionId, action, call.preparedChange?.itemName.orEmpty(), "refused")
    }

    final override suspend fun run(call: Call): Int {
        val change = checkNotNull(call.preparedChange)
        var outcome = "failed"
        val saved = try {
            change.commit().also { outcome = "ok" }
        } finally {
            audit().record(call.caller.connectionId, action, change.itemName, outcome)
        }
        saved[ID]?.jsonPrimitive?.longOrNull?.let(::findActivityItem)?.let { call.activitySubject = ActivitySubject(it) }
        call.emit(saved)
        return Exit.OK
    }

    protected fun parseId(call: Call): Long {
        val text = call.args.positionals.singleOrNull() ?: throw UsageException("give one id")
        return text.toLongOrNull()?.takeIf { it > 0 } ?: throw UsageException("an id is a whole number, got '$text'")
    }

    protected fun requireNoPositionals(call: Call) {
        call.args.positionals.firstOrNull()?.let { throw UsageException("unexpected '$it'; put each value after its option") }
    }

    companion object {
        const val ID = "id"
        const val DELETED = "deleted"
    }
}

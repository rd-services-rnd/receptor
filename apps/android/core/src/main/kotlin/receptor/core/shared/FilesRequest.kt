package receptor.core.shared

import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Description
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.items.buildItem
import java.time.Instant
import java.time.temporal.ChronoUnit

interface FileRequests {
    fun findAbilityRefusal(call: Call): CommandFailure?
    fun decide(request: FileRequest): FileRequestDecision
    fun showToOwner(request: FileRequest, agentName: String)
    val ownerName: String
}

class FilesRequest(
    private val requests: FileRequests,
    private val createId: () -> String,
    private val audit: () -> AuditLog,
    private val markUntrusted: suspend (Call) -> Unit,
) : Command() {
    override val name = "files request"
    override val usage = "\"<what you need>\""
    override val summary = "Ask the owner to share a folder or file"
    override val tier = Tier.METADATA
    override val details = "Answers at once. Run it again with the same words to see whether the owner has shared something."

    override fun describe(call: Call) = Description("Ask for a folder or file", done = "Asked for a folder or file")

    override suspend fun run(call: Call): Int {
        val words = RequestWords.parse(call.args.positionals.joinToString(" ").ifEmpty { throw UsageException(RequestWords.EMPTY) })
        requests.findAbilityRefusal(call)?.let { throw it }
        val id = call.caller.connectionId
        val request = FileRequest.build(createId(), id, words, call.io.clock.now())
        when (val decision = requests.decide(request)) {
            FileRequestDecision.Ask -> {
                audit().record(id, AuditAction.FILES_REQUEST, words.text)
                requests.showToOwner(request, call.caller.clientName)
                emitWaiting(call, request)
            }
            is FileRequestDecision.Waiting -> emitWaiting(call, decision.request)
            is FileRequestDecision.Shared -> {
                markUntrusted(call)
                call.emit(buildItem(STATE to JsonPrimitive("shared"), "path" to JsonPrimitive(decision.item.agentPath)))
            }
            FileRequestDecision.Declined -> throw FileReachText.buildDeclined(requests.ownerName)
            FileRequestDecision.Busy -> throw FileReachText.buildBusy()
        }
        return Exit.OK
    }

    private suspend fun emitWaiting(call: Call, request: FileRequest) {
        val expires = Instant.ofEpochMilli(request.expiresAtMs).truncatedTo(ChronoUnit.SECONDS).toString()
        call.emit(buildItem(STATE to JsonPrimitive("waiting"), "expires" to JsonPrimitive(expires)))
    }

    private companion object {
        const val STATE = "state"
    }
}

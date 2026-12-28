package receptor.core.cli

import receptor.core.Exit
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.mcp.jsonObjectOf

class NotifPost(
    private val audit: () -> AuditLog,
    private val post: (String, String) -> Unit,
) : Command() {
    override val name = "notif post"
    override val tier = Tier.ACT
    override val summary = "Post a message on the owner's phone"
    override val options = listOf(Opt("text", "TEXT", "one line of up to 240 characters"))
    override val arguments = ArgumentParser { args, record ->
        parseArgument(record) {
            val text = args.all("text").singleOrNull()
            if (args.positionals.isNotEmpty() || text == null || text.isBlank() ||
                text.codePointCount(0, text.length) > MAX_LENGTH || text.any(AgentLabel::isUnsafe)
            ) throw UsageException("Use --text with one line of up to $MAX_LENGTH characters.")
            text
        }
    }

    override suspend fun check(call: Call) {
        call.arguments(arguments).getOrThrow()
    }

    override fun describe(call: Call) = Description("Post a notification", done = "Posted a notification")

    override suspend fun run(call: Call): Int {
        publish(call)
        if (call.json) call.emit(jsonObjectOf("posted" to true)) else call.out("posted")
        return Exit.OK
    }

    @Synchronized
    private fun publish(call: Call) {
        val log = audit()
        val actor = call.caller.connectionId
        val recent = log.listWithActionsSince(setOf(AuditAction.NOTIF_POST.key), call.io.clock.now() - WINDOW_MS + 1)
            .filter { it.outcome == "ok" }
        if (recent.size >= PHONE_LIMIT || recent.count { it.actor == actor } >= AGENT_LIMIT) {
            throw Reasons.fail(Reason.BUSY, LIMIT_MESSAGE)
        }
        val sender = AgentLabel.build(call.caller)
        post(sender, call.arguments(arguments).getOrThrow())
        log.record(actor, AuditAction.NOTIF_POST, "")
    }

    companion object {
        const val LIMIT_MESSAGE = "Too many notifications. Try again in a minute."
        private const val MAX_LENGTH = 240
        private const val WINDOW_MS = 60_000L
        private const val PHONE_LIMIT = 10
        private const val AGENT_LIMIT = 3

    }
}

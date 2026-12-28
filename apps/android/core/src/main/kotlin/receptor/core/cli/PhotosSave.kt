package receptor.core.cli

import receptor.core.Exit
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.files.AppFolders
import receptor.core.files.FileSize
import receptor.core.files.FrontHome
import receptor.core.files.PathKind
import receptor.core.mcp.jsonObjectOf
import receptor.core.sandbox.SandboxAssignment

class PhotosSave(
    private val audit: () -> AuditLog,
    private val folders: () -> AppFolders,
    private val sandbox: (Call) -> SandboxAssignment?,
    private val save: suspend (Source) -> Saved,
) : Command() {
    class Saved(val uri: String, val name: String, val mimeType: String, val sizeBytes: Long)

    class Source internal constructor(
        val path: String,
        val assignment: SandboxAssignment?,
        private val contains: (String) -> Boolean,
    ) {
        fun requireInsideHome(actualPath: String) {
            if (!contains(actualPath)) throw Reasons.fail(Reason.NOT_FOUND, "Choose a file in your workspace.")
        }

        fun requireRegularFile(isRegular: Boolean) {
            if (!isRegular) throw Reasons.fail(Reason.FAILED, "Choose a regular file.")
        }

        fun requireSize(sizeBytes: Long) {
            if (sizeBytes !in 1..MAX_BYTES) throw Reasons.fail(Reason.FAILED, "Choose a non-empty file up to ${FileSize.toMegabytesText(MAX_BYTES)}.")
        }
    }

    override val name = "photos save"
    override val usage = "<file>"
    override val summary = "Save a workspace image or video to the phone's gallery"
    override val tier = Tier.OUTBOUND
    override fun outbound(call: Call) = Outbound.SHARES
    override val arguments = ArgumentParser { args, context, record ->
        parseArgument(record) {
            val raw = args.positionals.singleOrNull()?.takeIf { it.isNotBlank() && '\u0000' !in it }
                ?: throw UsageException("Choose one file.")
            CommandPath.parse(raw, context).value
        }
    }

    private fun source(call: Call): Source {
        val path = call.arguments(arguments).getOrThrow()
        val roots = folders()
        val own = sandbox(call)
        val home = FrontHome.parse(call.caller.connectionId)
        val source = Source(path, own) {
            if (own == null) roots.isInsideFrontHome(it, home) else roots.isInsideSandboxHome(it, own.slot)
        }
        source.requireInsideHome(path)
        return source
    }

    override suspend fun check(call: Call) {
        val file = source(call)
        file.requireRegularFile(call.io.requireShareablePath(file.path) == PathKind.FILE)
    }

    override fun describe(call: Call) = Description("Save to Photos", listOf("File" to
        call.arguments(arguments).getOrNull().orEmpty().substringAfterLast('/').filterNot(AgentLabel::isUnsafe)), done = "Saved to Photos")

    override fun recordRefusal(call: Call, failure: CommandFailure) {
        audit().record(call.caller.connectionId, AuditAction.PHOTOS_SAVE, "", "refused")
    }

    override suspend fun run(call: Call): Int {
        val log = audit()
        var outcome = "failed"
        val saved = try {
            save(source(call)).also { outcome = "ok" }
        } finally {
            log.record(call.caller.connectionId, AuditAction.PHOTOS_SAVE, "", outcome)
        }
        call.activitySubject = ActivitySubject(ActivityItem.SavedMedia(saved.uri))
        call.emit(jsonObjectOf("uri" to saved.uri, "name" to saved.name, "mimeType" to saved.mimeType, "sizeBytes" to saved.sizeBytes))
        return Exit.OK
    }

    companion object {
        const val MAX_BYTES = 100 * FileSize.BYTES_PER_MB
    }
}

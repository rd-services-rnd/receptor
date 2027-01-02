package receptor.core.cli

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.policy.CameraSessions
import receptor.core.Exit
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.mcp.jsonObjectOf

class CamPhoto(
    private val audit: () -> AuditLog,
    private val id: () -> String,
    private val capture: suspend (Call, Lens) -> Photo,
    internal val checkAccess: (Call) -> Unit,
    internal val sessions: CameraSessions,
) : Command() {
    enum class Lens { BACK, FRONT }
    data class Photo(val jpeg: ByteArray, val width: Int, val height: Int)

    override val name = "cam photo"
    override val tier = Tier.OUTBOUND
    override val asks = false
    override val summary = "Take one visible photo and save it as a JPEG"
    override val details = "Each photo has a three-second countdown. Only Autopilot and Full access skip approval. One approval covers both lenses and viewing these photos. Done or five minutes without a photo ends the session."
    override val options = listOf(
        Opt("lens", "back|front", "camera to use (default back)"),
        Opt("out", "PATH", "where to save the photo (default ~/.receptor/out/cam-<id>.jpg)"),
    )
    override val arguments = ArgumentParser { args, record ->
        parseArgument(record) {
            if (args.positionals.isNotEmpty() || args.all("out").size > 1 || args.all("lens").size > 1) {
                throw UsageException("Use cam photo [--lens back|front] [--out PATH].")
            }
            val lens = args.all("lens").singleOrNull() ?: "back"
            Lens.entries.firstOrNull { it.name.lowercase() == lens } ?: throw UsageException("Use --lens back or --lens front.")
        }
    }

    internal suspend fun withDeadline(call: Call, execute: suspend () -> Int): Int = try {
        sessions.startDeadline(call)
        withTimeoutOrNull(CameraSessions.CALL_MS) { execute() }
            ?: if (call.photoSaved) Exit.OK else throw Reasons.fail(Reason.UNAVAILABLE, "Camera request timed out.")
    } finally {
        sessions.cancelPending(call)
    }

    override suspend fun check(call: Call) {
        call.arguments(arguments).getOrThrow()
    }

    override fun describe(call: Call) = Description("Take a photo", done = "Took a photo")

    override fun recordRefusal(call: Call, failure: CommandFailure) {
        val lens = call.arguments(arguments).getOrNull() ?: return
        audit().record(call.caller.connectionId, AuditAction.CAM_PHOTO, lens.name.lowercase(), "refused")
    }

    override suspend fun run(call: Call): Int {
        val lens = call.arguments(arguments).getOrThrow()
        val log = audit()
        var outcome = "failed"
        try {
            val photo = capture(call, lens)
            checkAccess(call)
            val destination = call.outputPath ?: "~/.receptor/out/cam-${id()}.jpg"
            val context = currentCoroutineContext()
            val path = call.io.writePhoto(destination, photo.jpeg) { replace ->
                checkAccess(call)
                sessions.commit(call) {
                    context.ensureActive()
                    replace()
                }
            }
            sessions.recordSaved(call, path, photo.jpeg)
            call.photoSaved = true
            outcome = "ok"
            call.activitySubject = ActivitySubject(ActivityItem.File(path))
            if (call.json) call.emit(jsonObjectOf(
                "path" to path, "lens" to lens.name.lowercase(), "width" to photo.width, "height" to photo.height,
            )) else call.out(path)
            return Exit.OK
        } catch (failure: CommandFailure) {
            if (failure.refusal == Reason.DECLINED) outcome = "cancelled"
            throw failure
        } finally {
            log.record(call.caller.connectionId, AuditAction.CAM_PHOTO, lens.name.lowercase(), outcome)
        }
    }
}

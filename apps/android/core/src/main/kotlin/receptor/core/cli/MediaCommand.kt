package receptor.core.cli

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.mcp.jsonObjectOf

interface Playback {
    fun requireAccess(call: Call)
    fun isHidden(packageName: String): Boolean
    fun listSessions(): List<Session>
    fun getVolume(): Int
    fun setVolume(percent: Int)
    suspend fun markUntrusted(call: Call)

    enum class State(val key: String) { PLAYING("playing"), PAUSED("paused") }

    interface Session {
        val packageName: String
        val app: String
        val title: String?
        val artist: String?
        val state: State
        fun supports(action: MediaAction): Boolean
        fun requireControlAllowed()
        fun isSameSession(other: Session): Boolean
        fun send(action: MediaAction)
    }
}

enum class MediaAction(val command: String, val summary: String, val audit: AuditAction? = null) {
    STATUS("media status", "Check what's playing"),
    PLAY("media play", "Play", AuditAction.MEDIA_PLAY),
    PAUSE("media pause", "Pause", AuditAction.MEDIA_PAUSE),
    NEXT("media next", "Skip to the next track", AuditAction.MEDIA_NEXT),
    PREVIOUS("media previous", "Go back to the previous track", AuditAction.MEDIA_PREVIOUS),
    VOLUME("media volume", "Set media volume", AuditAction.MEDIA_VOLUME);

    val targetsSession get() = this != STATUS && this != VOLUME
}

class MediaCommand(
    private val action: MediaAction,
    private val playback: Playback,
    private val audit: () -> AuditLog,
) : Command() {
    override val name = action.command
    override val summary = action.summary
    override val tier = if (action == MediaAction.STATUS) Tier.READ else Tier.ACT
    override val usage = if (action == MediaAction.VOLUME) "<0-100>" else ""
    override val options = if (action.targetsSession) listOf(Opt("app", "PACKAGE", "choose a media session by app")) else emptyList()
    val targetsSession get() = action.targetsSession

    class Input(val pkg: String?, val percent: Int?) {
        var target: Playback.Session? = null
    }

    override val arguments = ArgumentParser { args, record ->
        parseArgument(record) {
            if (args.all("app").size > 1 || args.opt("app")?.isBlank() == true) throw UsageException("Choose one package with --app.")
            if (action == MediaAction.VOLUME) {
                val percent = args.positionals.singleOrNull()?.toIntOrNull()?.takeIf { it in 0..100 }
                    ?: throw UsageException("Choose a whole number from 0 to 100.")
                Input(null, percent)
            } else {
                if (args.positionals.isNotEmpty()) throw UsageException("Unexpected argument.")
                Input(args.opt("app"), null)
            }
        }
    }

    override suspend fun check(call: Call) {
        call.arguments(arguments).getOrThrow()
    }

    private fun listVisibleSessions() = playback.listSessions().filterNot { playback.isHidden(it.packageName) }

    private fun select(pkg: String?): Playback.Session {
        val matches = listVisibleSessions().filter { pkg == null || it.packageName == pkg }
        if (matches.isEmpty()) throw Reasons.fail(Reason.NOT_FOUND, "No matching media session.")
        val target = matches.singleOrNull() ?: matches.singleOrNull { it.state == Playback.State.PLAYING }
            ?: throw Reasons.fail(Reason.AMBIGUOUS, "More than one media session: " + matches.map { it.packageName }.distinct().sorted().joinToString(),
                "Choose a package with --app.")
        target.requireControlAllowed()
        if (!target.supports(action)) throw toUnsupportedFailure(target)
        return target
    }

    private fun toUnsupportedFailure(target: Playback.Session): CommandFailure {
        val message = when {
            action == MediaAction.PAUSE && target.state == Playback.State.PAUSED -> "${target.app} is already paused."
            action == MediaAction.PLAY && target.state == Playback.State.PLAYING -> "${target.app} is already playing."
            else -> "This app doesn't support $name."
        }
        return Reasons.fail(Reason.UNAVAILABLE, message)
    }

    override fun findRefusalBeforeAsking(call: Call): CommandFailure? = try {
        playback.requireAccess(call)
        val input = call.arguments(arguments).getOrThrow()
        if (targetsSession) input.target = select(input.pkg)
        null
    } catch (failure: CommandFailure) {
        failure
    }

    override fun describe(call: Call): Description? {
        val input = call.arguments(arguments).getOrNull() ?: return null
        val app = input.target?.app
        if (targetsSession && app == null) return null
        val fields = if (app == null) emptyList() else listOf("App" to app)
        return when (action) {
            MediaAction.STATUS -> Description(summary, done = "Checked what's playing")
            MediaAction.PLAY -> Description("$summary $app", done = "Played $app", app = app)
            MediaAction.PAUSE -> Description("$summary $app", done = "Paused $app", app = app)
            MediaAction.NEXT -> Description(summary, fields, "Skipped to the next track", app)
            MediaAction.PREVIOUS -> Description(summary, fields, "Went back to the previous track", app)
            MediaAction.VOLUME -> {
                val text = "$summary to ${input.percent}%"
                Description(text, done = text)
            }
        }
    }

    override fun recordRefusal(call: Call, failure: CommandFailure) = record(call, "refused")

    private fun record(call: Call, outcome: String) {
        action.audit?.let { audit().record(call.caller.connectionId, it, "", outcome) }
    }

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments).getOrThrow()
        var outcome = "failed"
        try {
            playback.requireAccess(call)
            when (action) {
                MediaAction.STATUS -> emitStatus(call)
                MediaAction.VOLUME -> playback.setVolume(requireNotNull(input.percent))
                else -> {
                    val target = select(input.pkg)
                    if (input.target?.isSameSession(target) != true) throw Reasons.fail(Reason.UNAVAILABLE, "The media session changed. Try again.")
                    target.send(action)
                }
            }
            outcome = "ok"
        } finally {
            record(call, outcome)
        }
        return Exit.OK
    }

    private suspend fun emitStatus(call: Call) {
        val sessions = listVisibleSessions()
        val rows = sessions.map {
            jsonObjectOf("app" to it.app, "package" to it.packageName, "title" to JsonPrimitive(it.title),
                "artist" to JsonPrimitive(it.artist), "state" to it.state.key)
        }
        if (sessions.any { it.title != null || it.artist != null }) playback.markUntrusted(call)
        call.emit(jsonObjectOf("volume" to playback.getVolume(), "playing" to JsonArray(rows)))
    }
}

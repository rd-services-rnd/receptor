package receptor.core.cli

import receptor.core.Exit
import receptor.core.files.PathKind
import receptor.core.files.PathKindResult
import java.io.File

class CommandPath private constructor(val value: String) {
    fun toOwnerText(home: String?): String =
        if (home != null && home.startsWith(APP_DATA) && value.startsWith("$home/")) "~" + value.removePrefix(home) else value

    companion object {
        private const val APP_DATA = "/data/"

        fun parse(raw: String, context: ArgumentContext): CommandPath {
            val file = when {
                raw.startsWith("/") -> File(raw)
                raw.startsWith("~/") -> File(context.home ?: throw CommandFailure(Exit.USAGE, "can't resolve ~ here"), raw.substring(2))
                else -> File(context.cwd ?: throw CommandFailure(Exit.USAGE, "use an absolute path"), raw)
            }
            return CommandPath(file.normalize().path)
        }
    }
}

suspend fun Io.requireShareablePath(path: String): PathKind = when (val result = readPathKind(path)) {
    PathKindResult.Unanswered -> throw Reasons.fail(Reason.UNAVAILABLE,
        "The receptor command gave no answer about $path; this receptor binary may be out of date.")
    is PathKindResult.Answered -> result.kind.takeIf { it.isShareable }
        ?: throw Reasons.fail(Reason.NOT_FOUND, NotFoundText.buildMissingPath(path))
}

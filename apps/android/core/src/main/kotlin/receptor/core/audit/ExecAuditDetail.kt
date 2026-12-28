package receptor.core.audit

import receptor.core.mcp.ReceptorCommandLine

object ExecAuditDetail {
    const val CALL = "call"
    const val COMMAND = "cmd"
    const val COMMAND_SHA256 = "cmd_sha256"
    const val STARTED = "started"
    const val JOB_STARTING = "starting job"
    const val JOB_ENDED = "ended"
    const val REFUSED_PREFIX = "refused: "
    const val REFUSED_WITHOUT_SHELL = REFUSED_PREFIX + "no-shell"
    private const val JOB_PREFIX = "job "
    private const val EXIT_PREFIX = "exit "

    private const val PROGRAM = "receptor"
    private const val QUOTES_AND_BLANKS = """[\s'"\\]+"""

    private enum class PrivateCommand(val group: String, val verb: String) {
        FILES_FETCH("files", "fetch"),
        CAM_PHOTO("cam", "photo"),
        NOTIF_POST("notif", "post"),
        ;

        val words = listOf(group, verb)
        val nameOnly = "$PROGRAM $group $verb"
        val mention = Regex("\\b$group$QUOTES_AND_BLANKS$verb\\b")
    }

    fun forActivity(execCommand: String): String {
        val accepted = ReceptorCommandLine.parse(execCommand) as? ReceptorCommandLine.Accepted ?: return execCommand
        return PrivateCommand.entries.find { it.words == accepted.argv.take(2) }?.nameOnly ?: execCommand
    }

    fun forActivityFromCommandLine(commandLine: String): String =
        PrivateCommand.entries.find { commandLine == it.nameOnly || commandLine.startsWith(it.nameOnly + " ") }?.nameOnly ?: commandLine

    fun couldHoldPrivateArguments(text: String): Boolean =
        PrivateCommand.entries.any { it.mention.containsMatchIn(text) && text != it.nameOnly }

    fun buildExitOutcome(exit: Int): String = EXIT_PREFIX + exit

    fun buildJobOutcome(jobId: String): String = JOB_PREFIX + jobId

    fun isJobStarted(outcome: String): Boolean = outcome.startsWith(JOB_PREFIX)

    fun isRefused(outcome: String): Boolean = outcome.startsWith(REFUSED_PREFIX)

    fun buildRefusedOutcome(reason: String): String = REFUSED_PREFIX + reason
}

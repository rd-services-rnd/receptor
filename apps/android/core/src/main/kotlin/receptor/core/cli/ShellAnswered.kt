package receptor.core.cli

object ShellAnswered {
    const val JOB_GROUP = "job"

    private val LIST_OR_KILL_ONE_JOB = Regex("""receptor $JOB_GROUP (list( --json)?|kill [A-Za-z0-9]+)""")

    fun isOnlyJobListOrKill(commandLine: String): Boolean = LIST_OR_KILL_ONE_JOB.matches(commandLine.trim())
}

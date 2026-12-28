package receptor.shell

private val processPrefix = Regex("""^Process\[pid=([0-9]+)\s*,""")

internal fun Process.leaderPid(): Int {
    val pid = processPrefix.find(toString())?.groupValues?.get(1)?.toIntOrNull()
    if (pid != null && pid > 1) return pid
    destroyForcibly()
    error("Could not identify the shell process")
}

package receptor.shell

import java.io.File
import java.io.IOException

data class ProcessStat(
    val pid: Int,
    val state: Char,
    val parentPid: Int,
    val processGroupId: Int,
    val sessionId: Int,
    val startTimeTicks: Long,
) {
    val isZombie: Boolean get() = state == ZOMBIE_STATE

    companion object {
        private const val ZOMBIE_STATE = 'Z'
        private const val PARENT_PID_INDEX = 1
        private const val PROCESS_GROUP_INDEX = 2
        private const val SESSION_ID_INDEX = 3
        private const val START_TIME_INDEX = 19
        private val WHITESPACE = Regex("\\s+")

        fun read(pid: Int, procRoot: File = File("/proc")): ProcessStat? {
            if (pid <= 0) return null
            val content = try {
                File(procRoot, "$pid/stat").readText(Charsets.UTF_8)
            } catch (e: IOException) {
                return null
            }
            return parse(content)?.takeIf { it.pid == pid }
        }

        fun parse(content: String): ProcessStat? {
            val open = content.indexOf('(')
            val close = content.lastIndexOf(')')
            if (open <= 0 || close <= open) return null
            val pid = content.substring(0, open).trim().toIntOrNull() ?: return null
            val tail = content.substring(close + 1).trimStart()
            if (tail.isEmpty()) return null
            val fields = tail.split(WHITESPACE)
            if (fields.size <= START_TIME_INDEX) return null
            val stateField = fields[0]
            if (stateField.length != 1) return null
            val parentPid = fields[PARENT_PID_INDEX].toIntOrNull() ?: return null
            val processGroupId = fields[PROCESS_GROUP_INDEX].toIntOrNull() ?: return null
            val sessionId = fields[SESSION_ID_INDEX].toIntOrNull() ?: return null
            val startTimeTicks = fields[START_TIME_INDEX].toLongOrNull() ?: return null
            if (pid <= 0 || startTimeTicks < 0L) return null
            return ProcessStat(pid, stateField[0], parentPid, processGroupId, sessionId, startTimeTicks)
        }
    }
}

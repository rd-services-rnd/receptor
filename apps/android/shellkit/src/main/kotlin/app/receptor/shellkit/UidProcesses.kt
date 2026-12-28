package app.receptor.shellkit

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants

object UidProcesses {
    private const val EVERY_PROCESS_THIS_UID_MAY_SIGNAL = -1

    fun killAllButThisOne(log: ShellLog): Boolean = try {
        Os.kill(EVERY_PROCESS_THIS_UID_MAY_SIGNAL, OsConstants.SIGKILL)
        log.recordEvent("Shell process kill sent")
        true
    } catch (e: ErrnoException) {
        if (e.errno == OsConstants.ESRCH) true else {
            log.recordFailure("Shell process kill failed")
            false
        }
    }
}

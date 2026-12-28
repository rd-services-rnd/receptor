package receptor.shell

import java.io.File

class ShellFolders(val home: File, val tmp: File) {
    val logDir get() = File(home, ".receptor/logs")

    val jobsDir get() = File(home, JOBS_PATH)

    val fileRoots by lazy { FileRoots(home, tmp) }

    companion object {
        const val JOBS_PATH = ".receptor/jobs"
    }
}

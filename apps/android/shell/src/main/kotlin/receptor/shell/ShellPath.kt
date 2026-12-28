package receptor.shell

import java.io.File

object ShellPath {
    private val SYSTEM_DIRS = listOf("/system/bin", "/system/xbin", "/product/bin", "/vendor/bin")

    fun agentBin(home: File) = File(home, "bin")

    fun build(bundledBin: File, home: File): String =
        (listOf(bundledBin.absolutePath) + SYSTEM_DIRS + agentBin(home).absolutePath).joinToString(":")
}

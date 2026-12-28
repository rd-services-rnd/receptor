package receptor.core.files

import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Wire

class AppFolders(private val dataDirs: AppDataDirs) {
    fun find(path: String): AppStorage {
        if (isInside(path, Wire.BROKER_PACKAGE)) return AppStorage.Front
        return SandboxSlot.entries.firstOrNull { isInside(path, it.packageName) }?.let(AppStorage::Sandbox) ?: AppStorage.Elsewhere
    }

    fun isInsideOwnSandbox(path: String, ownSandbox: SandboxSlot?): Boolean = ownSandbox != null && find(path) == AppStorage.Sandbox(ownSandbox)

    fun isInsideFrontHome(path: String, home: FrontHome): Boolean =
        listRoots(Wire.BROKER_PACKAGE).any { root -> AppStorage.isAtOrBelow(path, "$root/files/${home.home}") }

    fun isInsideSandboxHome(path: String, slot: SandboxSlot): Boolean =
        listRoots(slot.packageName).any { root -> AppStorage.isAtOrBelow(path, "$root/$HOME") }

    fun findSandboxHome(slot: SandboxSlot): String? = dataDirs.find(slot.packageName)?.let { "${it.trimEnd('/')}/$HOME" }

    private fun isInside(path: String, packageName: String): Boolean =
        listRoots(packageName).any { path.startsWith("$it/") }

    private fun listRoots(packageName: String): List<String> = dataDirs.find(packageName)?.let(::toRoots).orEmpty()

    companion object {
        private const val HOME = "files/home"
        private const val USER_0 = "/data/user/0/"
        private const val USER_0_ALIAS = "/data/data/"

        fun toRoots(dataDir: String): List<String> {
            val dir = dataDir.trimEnd('/')
            return when {
                dir.startsWith(USER_0) -> listOf(dir, USER_0_ALIAS + dir.removePrefix(USER_0))
                dir.startsWith(USER_0_ALIAS) -> listOf(dir, USER_0 + dir.removePrefix(USER_0_ALIAS))
                else -> listOf(dir)
            }
        }
    }
}

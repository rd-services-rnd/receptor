package receptor.shell

import java.io.File

class BundledTools(val files: File, private val libDir: File) {
    val home = File(files, "home")
    val bin = File(files, "bin")
    val tmp = File(files, "tmp")

    fun listBundled(): List<String> =
        libDir.listFiles { f -> f.name.startsWith("lib") && f.name.endsWith(".so") }
            ?.map { it.name.removePrefix("lib").removeSuffix(".so") }?.sorted().orEmpty()

    @Synchronized
    fun install() {
        listOf(home, tmp, ShellPath.agentBin(home)).forEach { it.mkdirs() }
        BundledLinks.restore(bin.toPath(), listBundled().associateWith { File(libDir, "lib$it.so").toPath() })
    }

    val path: String get() = ShellPath.build(bin, home)

    val shell: String get() = File(libDir, "libbash.so").takeIf { it.exists() }?.absolutePath ?: "/system/bin/sh"

    fun buildEnv(): Map<String, String> = buildMap {
        put("SSL_CERT_DIR", CERT_DIRS)
        put("RECEPTOR_HOME", home.absolutePath)
        put("SHELL", shell)
    }

    fun buildShellConfig() = ShellConfig(
        shell = shell,
        home = home,
        tmp = tmp,
        path = path,
        extraEnv = buildEnv(),
        setsid = SETSID,
        kill = KILL,
        restoreBundledBinaries = ::install,
    )

    companion object {
        const val CERT_DIRS = "/apex/com.android.conscrypt/cacerts:/system/etc/security/cacerts"
        private const val SETSID = "/system/bin/setsid"
        private const val KILL = "/system/bin/kill"
    }
}

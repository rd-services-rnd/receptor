package app.receptor.sandbox

import android.app.Application
import android.content.Context
import app.receptor.androidkit.AndroidImageCodec
import app.receptor.shellkit.NonBlockingRegularFiles
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import receptor.core.Ids
import receptor.core.sandbox.SandboxSlot
import receptor.shell.BundledTools
import receptor.shell.FileView
import receptor.shell.SandboxFiles
import receptor.shell.SandboxRunner
import receptor.shell.Shell
import java.io.File
import java.security.SecureRandom

class SandboxApp : Application() {
    private val random = SecureRandom()
    internal val ids = Ids(random::nextBytes, random::nextInt)

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ ->
        SandboxLog.recordFailure("Background task failed")
    })

    lateinit var slot: SandboxSlot
        private set
    lateinit var tools: BundledTools
        private set
    lateinit var shell: Shell
        private set
    lateinit var runner: SandboxRunner
        private set
    lateinit var fileView: FileView
        private set
    lateinit var files: SandboxFiles
        private set
    lateinit var egress: EgressBridge
        private set

    override fun onCreate() {
        super.onCreate()
        slot = requireNotNull(SandboxSlot.findByPackage(packageName)) { "this package is not a sandbox slot" }
        tools = BundledTools(filesDir, File(applicationInfo.nativeLibraryDir))
        val regularFiles = NonBlockingRegularFiles(SandboxLog)
        shell = Shell(
            tools.buildShellConfig(),
            ids,
            regularFiles,
            SandboxLog::recordFailure,
        )
        egress = EgressBridge(tools.tmp)
        runner = SandboxRunner(shell, scope, egress.socketPath, SandboxLog::recordFailure)
        fileView = FileView(AndroidImageCodec(SandboxLog::recordFailure), tools.home, shell.fileRoots, regularFiles)
        val appDataRoots = listOf(dataDir, createDeviceProtectedStorageContext().dataDir) + listSharedStorageDirs()
        files = SandboxFiles(filesDir, cacheDir, tools.home, tools.tmp, appDataRoots.distinct())
    }

    @Suppress("DEPRECATION")
    private fun listSharedStorageDirs(): List<File> =
        (externalMediaDirs + obbDirs).filterNotNull() + getExternalFilesDirs(null).filterNotNull().map(::getPackageDirOf)

    private fun getPackageDirOf(filesDir: File): File = checkNotNull(filesDir.parentFile)

    companion object {
        fun of(context: Context): SandboxApp = context.applicationContext as SandboxApp
    }
}

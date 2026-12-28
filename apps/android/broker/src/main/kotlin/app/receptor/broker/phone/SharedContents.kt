package app.receptor.broker.phone

import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.files.ContentStamp
import receptor.core.wire.FileReply
import java.io.File

class SharedContents(private val app: BrokerApp) {
    suspend fun requireStamp(path: String, sandbox: FileReply.Sandbox?): String =
        findStamp(path, sandbox) ?: throw Reasons.fail(Reason.UNAVAILABLE, "Receptor couldn't read $path.")

    suspend fun findStamp(path: String, sandbox: FileReply.Sandbox?): String? =
        BrokerLog.catchAndRecordFailureRethrowingCancellation("Shared content unreadable") {
            if (sandbox == null) withContext(Dispatchers.IO) { readStamp(File(path).canonicalFile) } else {
                app.codeSandboxes.readFileState(sandbox, path)?.let { ContentStamp.build(path, listOf(it.toFileState(path))) }
            }
        }.getOrNull()

    private fun readStamp(root: File): String {
        val rootState = Os.stat(root.path)
        val files = if (OsConstants.S_ISDIR(rootState.st_mode)) listFiles(root) else listOf(rootState.toFileState(root.path))
        return ContentStamp.build(root.path, files)
    }

    private fun listFiles(folder: File): List<ContentStamp.FileState> = folder.listFiles().orEmpty().flatMap { child ->
        val state = Os.lstat(child.path)
        when {
            OsConstants.S_ISDIR(state.st_mode) -> listFiles(child)
            OsConstants.S_ISREG(state.st_mode) -> listOf(state.toFileState(child.path))
            else -> emptyList()
        }
    }

    private fun StructStat.toFileState(path: String) =
        ContentStamp.FileState(path, st_size, st_mtim.tv_sec * NANOS_PER_SECOND + st_mtim.tv_nsec, st_ctim.tv_sec * NANOS_PER_SECOND + st_ctim.tv_nsec)

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
    }
}

package receptor.shell

import receptor.core.Clip
import receptor.core.Clock
import receptor.core.FailureRecorder
import receptor.core.Ids
import java.io.File
import java.io.IOException

object ExecOutput {
    fun createRunId(folders: ShellFolders, clock: Clock, ids: Ids): String {
        folders.logDir.mkdirs()
        folders.tmp.mkdirs()
        return "${clock.now() / 1000}-${ids.short()}"
    }

    fun logFile(folders: ShellFolders, runId: String): File = File(folders.logDir, "exec-$runId.log")

    fun finish(
        exitCode: Int,
        log: File,
        durationMs: Long,
        timedOut: Boolean,
        regularFiles: RegularFileOpener = RegularFileOpener.CHECK_THEN_OPEN,
        recordFailure: FailureRecorder,
        limit: Int = Clip.DEFAULT_LIMIT,
    ): ExecResult {
        val (text, truncated) = readClipped(log, regularFiles, recordFailure, limit)
        if (!truncated) log.delete()
        return ExecResult(exitCode, text, truncated, if (truncated) log.absolutePath else null, durationMs, timedOut)
    }

    fun readClipped(
        log: File,
        regularFiles: RegularFileOpener,
        recordFailure: FailureRecorder,
        limit: Int = Clip.DEFAULT_LIMIT,
    ): Pair<String, Boolean> {
        val input = regularFiles.openRegular(log)
        if (input == null) {
            recordFailure("Shell log is not a readable regular file")
            return "" to false
        }
        input.use {
            val size = it.channel.size()
            if (size <= limit) return it.readNBytes(size.toInt()).toString(Charsets.UTF_8) to false
            val head = it.readNBytes(Clip.headSize(limit))
            val tailSize = Clip.tailSize(limit)
            it.channel.position(size - tailSize)
            val tail = it.readNBytes(tailSize)
            return Clip.join(head, tail, size - head.size - tail.size) to true
        }
    }

    fun deleteExpired(folders: ShellFolders, clock: Clock, recordFailure: FailureRecorder, maxAgeMs: Long = MAX_LOG_AGE_MS) {
        val cutoff = clock.now() - maxAgeMs
        folders.logDir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        folders.jobsDir.listFiles()?.filter { File(it, "exit").exists() && it.lastModified() < cutoff }?.forEach { folder ->
            try {
                FileTrees.deleteWithoutFollowingLinks(folder.toPath())
            } catch (e: IOException) {
                recordFailure("Expired job deletion failed")
            }
        }
    }

    const val MAX_LOG_AGE_MS = 7L * 24 * 3600_000
}

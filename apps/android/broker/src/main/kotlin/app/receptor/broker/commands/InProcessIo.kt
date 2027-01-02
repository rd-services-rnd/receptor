package app.receptor.broker.commands

import receptor.core.Clock
import receptor.core.Exit
import receptor.core.FailureRecorder
import receptor.core.cli.CommandFailure
import receptor.core.cli.Io
import receptor.core.cli.IoFailure
import receptor.core.cli.StdinLimit
import receptor.core.files.PathKindResult
import receptor.shell.FileRoots
import receptor.shell.ShellFolders
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

internal class InProcessIo(
    private val output: OutputStream,
    stdin: String?,
    private val folders: ShellFolders,
    override val clock: Clock,
    private val recordFailure: FailureRecorder,
) : Io {
    private val outputLock = Any()
    private val stdinLock = Any()
    private val stdinBytes = (stdin ?: "").toByteArray(Charsets.UTF_8)
    private var stdinConsumed = false

    override val cwd: String = folders.home.absolutePath
    override val home: String = folders.home.absolutePath

    override suspend fun out(text: String) = writeOutput(text)

    override suspend fun err(text: String) = writeOutput(text)

    private fun writeOutput(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        synchronized(outputLock) {
            output.write(bytes)
        }
    }

    override suspend fun stdin(): ByteArray = ByteArrayOutputStream().also { copyStdin(it, StdinLimit.ORDINARY) }.toByteArray()

    override suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long {
        val bytes = synchronized(stdinLock) {
            if (stdinConsumed) return 0L
            stdinConsumed = true
            stdinBytes
        }
        if (bytes.size.toLong() > limit.maxBytes) throw CommandFailure(Exit.USAGE, limit.overLimitMessage)
        to.write(bytes)
        return bytes.size.toLong()
    }

    override suspend fun writeNewFile(path: String, input: java.io.InputStream) {
        val target = folders.fileRoots.findInside(java.io.File(path)) ?: throw IoFailure(Exit.DENIED, FileRoots.outsideMessage(path))
        if (!target.toPath().startsWith(folders.home.canonicalFile.toPath())) throw IoFailure(Exit.DENIED, FileRoots.outsideMessage(path))
        target.parentFile?.mkdirs()
        val output = Files.newOutputStream(target.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        var complete = false
        try {
            output.use { input.copyTo(it) }
            complete = true
        } finally {
            if (!complete && !target.delete()) recordFailure("Partial file removal failed")
        }
    }

    override suspend fun writePhoto(path: String, data: ByteArray, commit: (() -> Unit) -> Unit): String {
        val resolved = FileRoots.resolvePath(path, folders.home)
        val target = folders.fileRoots.findInside(resolved)
            ?: throw IoFailure(Exit.DENIED, FileRoots.outsideMessage(path))
        try {
            val folder = requireNotNull(target.parentFile)
            folder.mkdirs()
            val staged = java.io.File.createTempFile(".photo-", ".tmp", folder)
            var replaced = false
            try {
                staged.writeBytes(data)
                commit {
                    Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    replaced = true
                }
            } finally {
                if (!replaced && !staged.delete()) recordFailure("Temporary photo removal failed")
            }
        } catch (failure: IOException) {
            recordFailure("Photo write failed")
            throw IoFailure(Exit.SOFTWARE, "Couldn't save the photo.")
        }
        return resolved.path
    }

    override suspend fun writeFile(path: String, data: ByteArray): String {
        val resolved = FileRoots.resolvePath(path, folders.home, folders.home)
        val target = folders.fileRoots.findInside(resolved)
            ?: throw IoFailure(Exit.DENIED, FileRoots.outsideMessage(path))
        try {
            target.parentFile?.let { parent ->
                if (!parent.exists() && !parent.mkdirs()) throw IOException("couldn't create ${parent.path}")
            }
            FileOutputStream(target).use { it.write(data) }
        } catch (e: IOException) {
            recordFailure("In-process file write failed")
            throw IoFailure(Exit.SOFTWARE, "receptor: ${e.message}")
        }
        return resolved.path
    }

    override suspend fun readPathKind(path: String): PathKindResult =
        PathKindResult.Answered(folders.fileRoots.readPathKind(path, recordFailure))
}

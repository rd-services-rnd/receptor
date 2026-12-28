package app.receptor.sandbox

import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import app.receptor.shellkit.UidProcesses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import receptor.core.files.ViewOutcome
import receptor.core.mcp.ToolInputException
import receptor.core.mcp.ViewInput
import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxCall
import receptor.core.sandbox.SandboxCallRules
import receptor.core.sandbox.SandboxReadFile
import receptor.core.sandbox.SandboxLaunch
import receptor.core.sandbox.SandboxUsage
import receptor.core.sandbox.SandboxWriteFile
import receptor.shell.HomeArchive
import receptor.shell.ShownFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

class SandboxCalls(private val app: SandboxApp) {
    fun answer(call: SandboxCall, json: String, fd: ParcelFileDescriptor?, callback: IBinder? = null): SandboxAnswer = when (call) {
        SandboxCall.RUN -> run(CodeRunRequest.parse(json).toLaunch(), requireNotNull(fd), callback)
        SandboxCall.VIEW -> view(json, requireNotNull(fd))
        SandboxCall.READ_FILE -> readFile(SandboxReadFile.parse(json))
        SandboxCall.STOP_ALL -> stopAll()
        SandboxCall.WIPE -> wipe()
        SandboxCall.USAGE -> app.files.measure().let { size -> SandboxAnswer.AcceptedWithJson(SandboxUsage(size.bytes, app.runner.runningJobs, size.files).toJson()) }
        SandboxCall.WRITE_FILE -> writeFile(SandboxWriteFile.parse(json))
        SandboxCall.DISCARD_FILE -> discardFile(SandboxWriteFile.parse(json), requireNotNull(fd))
        SandboxCall.EXPORT_HOME -> exportHome()
        SandboxCall.IMPORT_HOME -> importHome(requireNotNull(fd))
        SandboxCall.EGRESS_ATTACH -> attachEgress(callback)
    }

    private fun attachEgress(callback: IBinder?): SandboxAnswer =
        if (app.egress.attach(callback)) SandboxAnswer.Accepted else SandboxAnswer.Refused

    private fun exportHome(): SandboxAnswer {
        val (read, write) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
        app.scope.launch(Dispatchers.IO) {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { HomeArchive(app.tools.home).write(it) }
            } catch (e: IOException) {
                SandboxLog.recordFailure("Sandbox home export failed")
            }
        }
        return SandboxAnswer.AcceptedWithFd(read)
    }

    private fun importHome(fd: ParcelFileDescriptor): SandboxAnswer = try {
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { HomeArchive(app.tools.home).read(it) }
        SandboxLog.recordEvent("Sandbox home imported")
        SandboxAnswer.Accepted
    } catch (e: IOException) {
        SandboxLog.recordFailure("Sandbox home import refused")
        SandboxAnswer.Refused
    }

    private fun run(launch: SandboxLaunch, fd: ParcelFileDescriptor, attach: IBinder?): SandboxAnswer {
        val runAttach = attach ?: run {
            closeStream(fd)
            SandboxLog.recordFailure("Sandbox run refused without an attach binder")
            return SandboxAnswer.Refused
        }
        val bridge = CodeRunBridge.start(
            app.slot.socketName,
            app.ids,
            app.scope,
            runAttach,
            SandboxLog::recordFailure,
            SandboxLog::recordEvent,
        ) ?: run {
            closeStream(fd)
            return SandboxAnswer.Refused
        }
        app.scope.launch(Dispatchers.IO) { app.shell.deleteExpired() }
        val started = app.runner.start(
            launch,
            FileInputStream(fd.fileDescriptor),
            FileOutputStream(fd.fileDescriptor),
            close = {
                bridge.close()
                closeStream(fd)
            },
            admitsFrame = SandboxCallRules::admitsFrame,
            binding = bridge.toRunBinding(),
        )
        return if (started) SandboxAnswer.Accepted else SandboxAnswer.Refused
    }

    private fun view(json: String, fd: ParcelFileDescriptor): SandboxAnswer {
        val shown = try {
            val input = ViewInput.parse(Json.parseToJsonElement(json).jsonObject) { SandboxLog.recordFailure(it) }
            val asked = app.fileView.resolve(input.path)
            app.fileView.show(asked, input).takeIf { SandboxCallRules.admitsView(it.outcome, it.bytes.size) }
                ?: ShownFile.withoutBytes(ViewOutcome.Unreadable(asked.path))
        } catch (e: ToolInputException) {
            ShownFile.withoutBytes(ViewOutcome.InputRefused(e.message.orEmpty()))
        }
        app.scope.launch(Dispatchers.IO) { writeThenClose(fd, shown.bytes) }
        return SandboxAnswer.AcceptedWithJson(SandboxBinder.encode(ViewOutcome.serializer(), shown.outcome))
    }

    private fun writeThenClose(fd: ParcelFileDescriptor, bytes: ByteArray) {
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(fd).use { it.write(bytes) }
        } catch (e: IOException) {
            SandboxLog.recordFailure("Sandbox view bytes write failed")
        }
    }

    private fun readFile(request: SandboxReadFile): SandboxAnswer {
        val file = app.files.findReadable(request.path) ?: return SandboxAnswer.Refused
        return openRegularFile(file, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK) { path ->
            app.files.findReadable(path) == file
        }
    }

    private fun writeFile(request: SandboxWriteFile): SandboxAnswer =
        app.files.createWritable(request.path) { file ->
            openRegularFile(file, OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL) { path ->
                app.files.findWritable(path) == file
            }
        } ?: SandboxAnswer.Refused

    private fun discardFile(request: SandboxWriteFile, fd: ParcelFileDescriptor): SandboxAnswer {
        return fd.use {
            val file = app.files.findWritable(request.path) ?: return SandboxAnswer.Refused
            try {
                val opened = Os.fstat(fd.fileDescriptor)
                val current = Os.lstat(file.path)
                if (opened.st_dev != current.st_dev || opened.st_ino != current.st_ino) return SandboxAnswer.Refused
                if (file.delete()) SandboxAnswer.Accepted else {
                    SandboxLog.recordFailure("Sandbox upload discard failed")
                    SandboxAnswer.Refused
                }
            } catch (e: ErrnoException) {
                SandboxLog.recordFailure("Sandbox upload discard failed")
                SandboxAnswer.Refused
            }
        }
    }

    private fun openRegularFile(file: File, flags: Int, isConfined: (String) -> Boolean): SandboxAnswer {
        val fd = try {
            Os.open(file.path, flags or OsConstants.O_NOFOLLOW, OWNER_READ_WRITE)
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.EEXIST && (flags and OsConstants.O_EXCL) != 0) return SandboxAnswer.FileAlreadyExists
            SandboxLog.recordFailure("Sandbox file open failed")
            return SandboxAnswer.Refused
        }
        try {
            try {
                if (!OsConstants.S_ISREG(Os.fstat(fd).st_mode)) return SandboxAnswer.Refused
                val copy = ParcelFileDescriptor.dup(fd)
                try {
                    val openedPath = Os.readlink("/proc/self/fd/${copy.fd}")
                    if (openedPath != file.path || !isConfined(openedPath)) {
                        copy.close()
                        return SandboxAnswer.Refused
                    }
                    return SandboxAnswer.AcceptedWithFd(copy)
                } catch (e: Exception) {
                    copy.close()
                    throw e
                }
            } finally {
                Os.close(fd)
            }
        } catch (e: ErrnoException) {
            SandboxLog.recordFailure("Sandbox file open failed")
            return SandboxAnswer.Refused
        }
    }

    private fun stopAll(): SandboxAnswer {
        app.egress.stop()
        return if (app.runner.stopRuns { UidProcesses.killAllButThisOne(SandboxLog) }) SandboxAnswer.Accepted else SandboxAnswer.Refused
    }

    private fun wipe(): SandboxAnswer {
        if (stopAll() != SandboxAnswer.Accepted) return SandboxAnswer.Refused
        app.files.deleteAll()
        app.tools.install()
        SandboxLog.recordEvent("Sandbox wiped")
        return SandboxAnswer.Accepted
    }

    private companion object {
        const val OWNER_READ_WRITE = 0b110_000_000
    }

    private fun closeStream(fd: ParcelFileDescriptor) {
        try {
            Os.shutdown(fd.fileDescriptor, OsConstants.SHUT_RDWR)
        } catch (e: ErrnoException) {
            SandboxLog.recordFailure("Sandbox run stream shutdown failed")
        }
        try {
            fd.close()
        } catch (e: IOException) {
            SandboxLog.recordFailure("Sandbox run stream close failed")
        }
    }
}

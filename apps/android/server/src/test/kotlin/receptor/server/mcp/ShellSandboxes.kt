package receptor.server.mcp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.JsonObject
import receptor.core.mcp.ViewInput
import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxSlot
import receptor.shell.FileView
import receptor.shell.ImageCodec
import receptor.shell.SandboxFiles
import receptor.shell.SandboxRunner
import receptor.shell.Shell
import receptor.shell.ShownFile
import receptor.server.files.JvmImageCodec
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

class ShellSandboxes(
    private val shell: Shell,
    private val home: File,
    tmp: File,
    images: ImageCodec = JvmImageCodec,
    private val installed: Set<SandboxSlot> = SandboxSlot.entries.toSet(),
) : Sandboxes {
    override val runPlaces = SandboxRunPlaces()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runner = SandboxRunner(shell, scope) {}
    private val view = FileView(images, home, shell.fileRoots)
    private val files = SandboxFiles(home.parentFile, File(home.parentFile, "cache"), home, tmp)
    val runs = CopyOnWriteArrayList<Pair<SandboxSlot, SandboxRun>>()
    val views = CopyOnWriteArrayList<SandboxSlot>()

    override fun findHome(slot: SandboxSlot): String? = home.path.takeIf { slot in installed }

    override suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream? {
        if (slot !in installed) return null
        runs += slot to run
        val (front, sandbox) = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val front = Socket(server.inetAddress, server.localPort)
            front to server.accept()
        }
        runner.start(CodeRunRequest(run.cmd, run.cwd, run.timeoutMs, run.background, run.trigger).toLaunch(), sandbox.getInputStream(), sandbox.getOutputStream(), close = { sandbox.close() })
        return SandboxStream(front.getInputStream(), front.getOutputStream()) { front.close() }
    }

    override suspend fun view(slot: SandboxSlot, arguments: JsonObject, grant: String): ShownFile? {
        if (slot !in installed) return null
        views += slot
        val input = ViewInput.parse(arguments) {}
        return view.show(view.resolve(input.path), input)
    }

    override suspend fun openFile(sandbox: receptor.core.wire.FileReply.Sandbox, path: String): OpenedFile? {
        if (sandbox.slot !in installed) return null
        val file = files.findReadable(path) ?: return null
        return OpenedFile(file.inputStream(), file.length())
    }

    override suspend fun createFile(sandbox: receptor.core.wire.FileReply.Sandbox, path: String): SandboxFileCreation {
        if (sandbox.slot !in installed) return SandboxFileCreation.Unavailable
        return files.createWritable(path) { file ->
            if (!file.createNewFile()) return@createWritable SandboxFileCreation.AlreadyExists
            val out = file.outputStream()
            SandboxFileCreation.Created(SandboxUpload(out, { file.delete() }, out::close))
        } ?: SandboxFileCreation.Unavailable
    }
}

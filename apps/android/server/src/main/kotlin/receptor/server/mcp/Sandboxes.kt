package receptor.server.mcp

import kotlinx.serialization.json.JsonObject
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.FileReply
import receptor.shell.ShownFile
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

class SandboxStream(val frames: InputStream, val holds: OutputStream, private val onClose: () -> Unit) : Closeable {
    override fun close() = onClose()
}

class OpenedFile(val input: InputStream, val sizeBytes: Long) : Closeable {
    override fun close() = input.close()
}

class SandboxUpload(val output: OutputStream, private val onDiscard: suspend () -> Unit, private val onClose: () -> Unit) : Closeable {
    suspend fun discard() = onDiscard()

    override fun close() = onClose()
}

sealed interface SandboxFileCreation {
    class Created(val upload: SandboxUpload) : SandboxFileCreation
    data object AlreadyExists : SandboxFileCreation
    data object Unavailable : SandboxFileCreation
}

interface Sandboxes {
    val runPlaces: SandboxRunPlaces

    fun findHome(slot: SandboxSlot): String?

    suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream?

    suspend fun view(slot: SandboxSlot, arguments: JsonObject, grant: String): ShownFile?

    suspend fun openFile(sandbox: FileReply.Sandbox, path: String): OpenedFile?

    suspend fun createFile(sandbox: FileReply.Sandbox, path: String): SandboxFileCreation

    object None : Sandboxes {
        override val runPlaces: SandboxRunPlaces get() = SandboxRunPlaces()

        override fun findHome(slot: SandboxSlot): String? = null

        override suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream? = null

        override suspend fun view(slot: SandboxSlot, arguments: JsonObject, grant: String): ShownFile? = null

        override suspend fun openFile(sandbox: FileReply.Sandbox, path: String): OpenedFile? = null

        override suspend fun createFile(sandbox: FileReply.Sandbox, path: String): SandboxFileCreation = SandboxFileCreation.Unavailable
    }
}

package receptor.server.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import receptor.core.wire.FileReply
import receptor.server.mcp.OpenedFile
import receptor.server.mcp.SandboxFileCreation
import receptor.server.mcp.SandboxUpload
import receptor.server.mcp.Sandboxes
import java.io.File
import java.io.IOException
import java.nio.file.Files

class SandboxLinkFiles(
    private val sandboxes: Sandboxes,
    private val staging: File,
    private val recordFailure: (String) -> Unit,
) {
    private data class Delivery(val path: String, val bytes: Long, val upload: SandboxUpload)

    suspend fun open(sandbox: FileReply.Sandbox, path: String): OpenedFile? = sandboxes.openFile(sandbox, path)

    fun createStagingFolder(): File {
        staging.mkdirs()
        return Files.createTempDirectory(staging.toPath(), STAGING_PREFIX).toFile()
    }

    suspend fun deliver(
        sandbox: FileReply.Sandbox,
        dir: String,
        staged: List<Pair<File, Long>>,
        claim: suspend () -> Boolean,
    ): List<Pair<String, Long>>? {
        val deliveries = mutableListOf<Delivery>()
        var isClaimed = false
        try {
            for ((file, bytes) in staged) {
                val delivery = openDestination(sandbox, dir, file.name, bytes)
                deliveries += delivery
                withContext(Dispatchers.IO) {
                    delivery.upload.output.use { out -> file.inputStream().use { it.copyTo(out) } }
                }
            }
            isClaimed = claim()
            return if (isClaimed) deliveries.map { it.path to it.bytes } else null
        } finally {
            withContext(NonCancellable) {
                deliveries.forEach { delivery ->
                    delivery.upload.use {
                        if (!isClaimed) {
                            try {
                                it.discard()
                            } catch (e: Exception) {
                                recordFailure("Sandbox upload rollback failed")
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun openDestination(sandbox: FileReply.Sandbox, dir: String, name: String, bytes: Long): Delivery {
        for (attempt in 0 until MAX_NAME_ATTEMPTS) {
            val path = File(dir, UploadName.buildCandidate(name, attempt)).path
            when (val creation = sandboxes.createFile(sandbox, path)) {
                is SandboxFileCreation.Created -> return Delivery(path, bytes, creation.upload)
                SandboxFileCreation.AlreadyExists -> continue
                SandboxFileCreation.Unavailable -> throw IOException("the sandbox couldn't create the upload")
            }
        }
        throw IOException("the sandbox refused every name for the upload")
    }

    private companion object {
        const val STAGING_PREFIX = "upload"
        const val MAX_NAME_ATTEMPTS = 100
    }
}

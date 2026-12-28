package receptor.server.files

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.FileReply
import receptor.shell.ShownFile
import receptor.server.mcp.OpenedFile
import receptor.server.mcp.SandboxFileCreation
import receptor.server.mcp.SandboxStream
import receptor.server.mcp.SandboxUpload
import receptor.server.mcp.Sandboxes
import receptor.server.mcp.SandboxRunPlaces
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SandboxLinkFilesTest {
    private val root = Files.createTempDirectory("sandbox-upload").toFile()
    private val sandbox = FileReply.Sandbox(SandboxSlot.OFFLINE1, "assignment")
    private val files = mutableMapOf<String, ByteArrayOutputStream>()
    private val discarded = mutableListOf<String>()
    private val transfers = SandboxLinkFiles(object : Sandboxes {
        override val runPlaces = SandboxRunPlaces()
        override fun findHome(slot: SandboxSlot): String? = error("Unexpected home lookup")
        override suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream? = error("Unexpected run")
        override suspend fun view(slot: SandboxSlot, arguments: JsonObject, grant: String): ShownFile? = error("Unexpected view")
        override suspend fun openFile(sandbox: FileReply.Sandbox, path: String): OpenedFile? = error("Unexpected read")
        override suspend fun createFile(sandbox: FileReply.Sandbox, path: String): SandboxFileCreation {
            assertEquals(this@SandboxLinkFilesTest.sandbox, sandbox)
            val output = ByteArrayOutputStream()
            files[path] = output
            return SandboxFileCreation.Created(SandboxUpload(output, {
                files.remove(path)
                discarded += path
            }, output::close))
        }
    }, root) { error(it) }

    @AfterTest fun deleteRoot() { root.deleteRecursively() }

    @Test fun anUploadIsClaimedOnlyAfterItsBytesReachTheSandbox() = runTest {
        val file = root.resolve("report.txt").apply { writeText("ready") }
        val dest = "/sandbox/home/inbox/report.txt"
        val result = transfers.deliver(sandbox, "/sandbox/home/inbox", listOf(file to 5L)) {
            assertEquals("ready", files[dest]?.toString())
            true
        }
        assertEquals(listOf(dest to 5L), result)
        assertEquals(emptyList(), discarded)
    }

    @Test fun anUnavailableSandboxIsTriedOnce() = runTest {
        var attempts = 0
        val unavailable = object : Sandboxes by Sandboxes.None {
            override suspend fun createFile(sandbox: FileReply.Sandbox, path: String): SandboxFileCreation {
                attempts++
                return SandboxFileCreation.Unavailable
            }
        }
        val transfers = SandboxLinkFiles(unavailable, root) { error(it) }
        val file = root.resolve("report.txt").apply { writeText("ready") }
        assertFailsWith<IOException> {
            transfers.deliver(sandbox, "/sandbox/home/inbox", listOf(file to 5L)) { error("Unexpected claim") }
        }
        assertEquals(1, attempts)
    }

    @Test fun anExpiredUploadDiscardsEveryDestinationItCreated() = runTest {
        val first = root.resolve("one.txt").apply { writeText("one") }
        val second = root.resolve("two.txt").apply { writeText("two") }
        val result = transfers.deliver(sandbox, "/sandbox/home/inbox", listOf(first to 3L, second to 3L)) { false }
        assertNull(result)
        assertEquals(listOf("/sandbox/home/inbox/one.txt", "/sandbox/home/inbox/two.txt"), discarded)
        assertEquals(emptyMap(), files)
    }
}

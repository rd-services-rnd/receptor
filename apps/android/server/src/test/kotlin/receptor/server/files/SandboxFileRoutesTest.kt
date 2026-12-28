package receptor.server.files

import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import receptor.core.testIds
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.FileReply
import receptor.shell.Shell
import receptor.shell.ShellConfig
import receptor.server.mcp.ShellSandboxes
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SandboxFileRoutesTest {
    private val root = Files.createTempDirectory("sandbox-file-routes").toFile()
    private val home = root.resolve("files/home").apply { mkdirs() }
    private val tmp = root.resolve("files/tmp")
    private val slot = FileReply.Sandbox(SandboxSlot.OFFLINE1, "assignment")
    private val shared = home.resolve("report.txt")
    private val staging = root.resolve("staging")
    private val shell = Shell(ShellConfig("sh", home, tmp, ""), testIds()) { error(it) }
    private val uploads = mutableListOf<Pair<String, Long>>()
    private var used = false
    private val links = object : FileLinks {
        override val sandboxFiles = SandboxLinkFiles(ShellSandboxes(shell, home, tmp), staging) { error(it) }
        override suspend fun peekShare(token: String) = SharedFile(shared.path, slot)
        override suspend fun claimShare(token: String) = peekShare(token)
        override suspend fun peekUpload(token: String) = if (used) null else UploadTarget(home.path, 100, slot)
        override suspend fun claimUpload(token: String) = peekUpload(token)?.also { used = true }
        override suspend fun uploaded(token: String, path: String, bytes: Long) {
            uploads += path to bytes
            val folder = checkNotNull(staging.listFiles()).single()
            Files.createSymbolicLink(folder.resolve("link").toPath(), home.toPath())
        }
    }

    @AfterTest fun deleteRoot() { root.deleteRecursively() }

    @Test fun aSandboxShareStreamsTheFileWithItsName() = testApplication {
        shared.writeText("ready")
        application { routing { fileRoutes { links } } }
        val response = client.get("/f/share/report.txt")
        assertEquals(200, response.status.value)
        assertEquals("ready", response.bodyAsText())
        assertTrue(response.headers["Content-Disposition"].orEmpty().contains("report.txt"))
    }

    @Test fun aSandboxUploadPreservesAnExistingFileAndReportsTheSuffixedName() = testApplication {
        shared.writeText("first")
        application { routing { fileRoutes { links } } }
        val response = client.put("/u/upload/report.txt") { setBody("second") }
        val saved = home.resolve("report-1.txt")
        assertEquals(200, response.status.value)
        assertEquals("ok report-1.txt\n", response.bodyAsText())
        assertEquals("first", shared.readText())
        assertEquals("second", saved.readText())
        assertEquals(listOf(saved.path to 6L), uploads)
        assertEquals(404, client.put("/u/upload/repeated.txt") { setBody("repeat") }.status.value)
        assertTrue(staging.list().orEmpty().isEmpty())
    }
}

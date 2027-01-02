package receptor.server.files

import receptor.core.files.ViewOutcome
import receptor.server.mcp.ToolAudit
import receptor.server.mcp.SessionPhotoViewer
import receptor.shell.ShownFile
import receptor.server.TemporaryHomes
import receptor.core.files.FrontHome
import receptor.shell.FrontHomes

import receptor.shell.FileRoots
import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolName
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.RecordingCallGrants
import receptor.server.mcp.ReceptorProcessRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ViewRootsTest : TemporaryHomes() {
    private val base: File = createTestFolder("receptor-roots")
    private val frontHomes = FrontHomes(base)
    private val ctx = ToolContext(Principal("k", "c", "T", "g", receptor.core.wire.ExecMode.RECEPTOR), "T") {}
    private val folders = frontHomes.getFolders(FrontHome.parse(ctx.principal.connectionId))
    private val home = folders.home.apply { mkdirs() }
    private val tmp = folders.tmp.apply { mkdirs() }
    private val outside = File(base, "shared_prefs").apply { mkdirs() }
    private val secret = File(outside, "runtime.xml").apply { writeText("<token>secret</token>\n") }
    private val records = mutableListOf<Pair<ToolName, String>>()
    private val tools = ReceptorTools(ReceptorProcessRunner(), { _, tool, detail, _ -> records += tool to detail }, RecordingCallGrants(), images = JvmImageCodec, frontHomes = frontHomes, recordInputFailure = {}, ids = testIds())

    private suspend fun view(path: String) = tools.call("view", JsonObject(mapOf("path" to JsonPrimitive(path))), ctx)

    @Test fun viewOnlyUsesSessionPhotosInsideTheAgentsRootsAndOtherFilesStillAsk() = runTest {
        val photo = File(home, "camera.jpg")
        val checked = mutableListOf<File>()
        val audit = object : ToolAudit {
            override val sessionPhotos = SessionPhotoViewer { principal, file, _ ->
                assertEquals(ctx.principal, principal)
                checked += file
                if (file == photo) ShownFile(ViewOutcome.Image(file.path, "image/jpeg", 1, 1, 1, 1), byteArrayOf(1, 2, 3)) else null
            }

            override suspend fun record(principal: Principal, tool: ToolName, detail: String, outcome: String) {
                records += tool to detail
            }
        }
        val cameraTools = ReceptorTools(ReceptorProcessRunner(), audit, RecordingCallGrants(), images = JvmImageCodec, frontHomes = frontHomes, recordInputFailure = {}, ids = testIds())
        suspend fun show(path: String) = cameraTools.call("view", JsonObject(mapOf("path" to JsonPrimitive(path))), ctx)
        assertTrue(show(secret.path).isError)
        assertTrue(checked.isEmpty())
        val result = show(photo.name)
        assertFalse(result.isError)
        assertTrue("AQID" in result.content.toString())
        assertTrue(records.isEmpty())
        val other = File(home, "notes.txt").apply { writeText("notes") }
        assertFalse(show(other.name).isError)
        assertEquals(listOf(photo, other), checked)
        assertEquals(listOf(ToolName.VIEW to other.path), records)
    }

    @Test fun filesInTheHomeAndTmpAreShown() = runTest {
        File(home, "notes.txt").writeText("hello\n")
        File(tmp, "out.txt").writeText("there\n")
        assertFalse(view("notes.txt").isError)
        assertFalse(view(File(tmp, "out.txt").absolutePath).isError)
    }

    @Test fun aFileOutsideTheRootsIsRefusedWithoutBeingReportedOrRead() = runTest {
        val r = view(secret.absolutePath)
        assertTrue(r.isError)
        assertFalse(r.content.toString().contains("secret</token>"))
        assertTrue(r.content.toString().contains("only shows files in your home, your tmp folder and shared storage"), r.content.toString())
        assertTrue(records.isEmpty())
    }

    @Test fun aSymlinkInTheHomeThatPointsOutsideIsRefused() = runTest {
        Files.createSymbolicLink(File(home, "prefs").toPath(), outside.toPath())
        Files.createSymbolicLink(File(home, "link.xml").toPath(), secret.toPath())
        assertTrue(view("prefs/runtime.xml").isError)
        assertTrue(view("link.xml").isError)
        assertFalse(view("link.xml").content.toString().contains("secret</token>"))
        assertTrue(records.isEmpty())
    }

    @Test fun dotDotOutOfTheHomeIsRefused() = runTest {
        assertTrue(view("../shared_prefs/runtime.xml").isError)
        assertFalse(view("../shared_prefs/runtime.xml").content.toString().contains("secret</token>"))
    }

    @Test fun aMissingFileOutsideTheRootsIsRefusedTheSameWay() = runTest {
        assertEquals(view(secret.absolutePath).content.toString().replace(secret.path, "X"), view(File(outside, "missing").absolutePath).content.toString().replace(File(outside, "missing").path, "X"))
        assertTrue(records.isEmpty())
    }

    @Test fun aMissingFileInsideTheRootsIsReported() = runTest {
        val missing = File(home, "missing")
        val result = view(missing.path)
        assertTrue(result.isError)
        assertTrue(result.content.toString().contains("No such file: ${missing.path}"))
        assertEquals(listOf(ToolName.VIEW to missing.path), records)
    }

    @Test fun sharedStorageIsARoot() {
        assertTrue(FileRoots(home, tmp).contains(File("/storage/emulated/0/Download/a.pdf")))
        assertTrue(FileRoots(home, tmp).contains(File("/sdcard/Download/a.pdf")))
        assertFalse(FileRoots(home, tmp).contains(File("/storageX/a")))
        assertFalse(FileRoots(home, tmp).contains(File("/data/data/app.receptor.runtime/shared_prefs/x.xml")))
    }
}

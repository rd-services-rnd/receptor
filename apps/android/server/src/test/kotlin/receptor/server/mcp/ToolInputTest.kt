package receptor.server.mcp

import receptor.server.TemporaryHomes
import receptor.core.files.FrontHome
import receptor.shell.FrontHomes

import receptor.shell.ImageCodec
import receptor.shell.RenderedImage
import receptor.shell.Shell
import receptor.shell.ShellConfig
import receptor.core.testIds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolInputException
import receptor.server.files.JvmImageCodec
import java.io.File
import java.nio.channels.FileChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ToolInputTest : TemporaryHomes() {
    private val inputFailures = mutableListOf<String>()
    private val home = createTestFolder("receptor-input")
    private val frontHomes = FrontHomes(home)
    private val viewContext = ToolContext(Principal("connection", "client", "Authenticated", "grant", receptor.core.wire.ExecMode.RECEPTOR), "Untrusted") {}
    private val viewHome = frontHomes.getFolders(FrontHome.parse(viewContext.principal.connectionId)).home.apply { mkdirs() }
    private val shell = Shell(ShellConfig("/bin/sh", home, File(home, "tmp"), "/usr/bin:/bin"), ids = testIds()) {}
    private val records = mutableListOf<Pair<String, String>>()
    private val sandboxes = ShellSandboxes(shell, home, File(home, "tmp"))
    private val tools = ReceptorTools(ReceptorProcessRunner(), { _, tool, detail, _ -> records += tool.key to detail }, RecordingCallGrants(), images = JvmImageCodec, frontHomes = frontHomes, sandboxes = sandboxes, recordInputFailure = inputFailures::add, ids = testIds())
    private val context = ToolContext(Principal("connection", "client", "Authenticated", "grant", receptor.core.wire.ExecMode.SHELL), "Untrusted") {}

    private fun args(text: String) = receptor.core.ReceptorJson.parseToJsonElement(text).jsonObject

    @Test fun execRejectsMissingBlankAndNonStringCommandsBeforeAudit() = runTest {
        for (value in listOf("null", "42", "false", "[]", "{}", "\"\"", "\"  \"")) {
            val error = assertFailsWith<ToolInputException> { tools.call("exec", args("""{"cmd":$value}"""), context) }
            assertEquals("cmd is required", error.message)
        }
        assertEquals(emptyList(), records)
    }

    @Test fun execKeepsCommandTextAndUsesAuthenticatedEnvironment() = runTest {
        val result = tools.call("exec", buildJsonObject {
            put("cmd", "  printf 'kept  as sent'  ")
            put("cwd", home.path)
            put("background", "FALSE")
            put("timeout_s", "1.9")
        }, context)
        assertEquals(JsonPrimitive("kept  as sent"), result.structured!!.jsonObject["output"])
        val run = sandboxes.runs.single().second
        assertEquals("  printf 'kept  as sent'  ", run.cmd)
        assertEquals("Authenticated" to "rc_call1", run.call.client to run.call.grant)
        assertEquals(JsonPrimitive(0), result.structured!!.jsonObject["exit_code"])
    }

    @Test fun backgroundAcceptsStringTrueAndChecksAvailabilityAfterCommand() = runTest {
        assertEquals("cmd is required", assertFailsWith<ToolInputException> {
            tools.call("exec", args("""{"cmd":false,"background":"true"}"""), context)
        }.message)
        assertEquals("background jobs aren't available here", assertFailsWith<ToolInputException> {
            tools.call("exec", args("""{"cmd":"echo ok","background":"true"}"""), context)
        }.message)
        assertEquals(emptyList(), records)
    }

    @Test fun viewRejectsMissingPathBeforeAuditButMissingFilesWinOverCropAndLines() = runTest {
        assertEquals("path is required", assertFailsWith<ToolInputException> {
            tools.call("view", args("""{"path":17,"crop":"bad","lines":"bad"}"""), viewContext)
        }.message)
        assertEquals(emptyList(), records)
        val result = tools.call("view", args("""{"path":"missing","crop":"bad","lines":"bad"}"""), viewContext)
        assertTrue(result.isError)
        assertEquals(listOf("Invalid view crop", "Invalid view lines"), inputFailures)
        assertEquals("No such file: ${File(viewHome, "missing").path}", result.content.single()["text"]!!.jsonPrimitive.content)
        assertEquals(listOf("view" to File(viewHome, "missing").path), records)
    }

    @Test fun folderAndBinaryRefusalsKeepTheirExactTextAndValidationOrder() = runTest {
        File(viewHome, "folder").mkdir()
        File(viewHome, "binary").writeBytes(byteArrayOf(0, 1, 2, 3))
        val folder = tools.call("view", args("""{"path":"folder","crop":"bad"}"""), viewContext)
        assertEquals("${File(viewHome, "folder").path} is a folder. Use exec with ls.", folder.content.single()["text"]!!.jsonPrimitive.content)
        assertEquals("crop is x,y,w,h in pixels", assertFailsWith<ToolInputException> {
            tools.call("view", args("""{"path":"binary","crop":"bad"}"""), viewContext)
        }.message)
        val binary = tools.call("view", args("""{"path":"binary","lines":"bad"}"""), viewContext)
        assertEquals("${File(viewHome, "binary").path} is binary (4 bytes). Use exec (e.g. file, xxd, sqlite3) or receptor files share.", binary.content.single()["text"]!!.jsonPrimitive.content)
    }

    @Test fun cropAndLineErrorsAreExactAndFollowTheViewAudit() = runTest {
        File(viewHome, "text").writeText("first\nsecond\n")
        for ((field, value, message) in listOf(
            Triple("crop", "1,2,3", "crop is x,y,w,h in pixels"),
            Triple("crop", "1,x,3,4", "crop is x,y,w,h in pixels"),
            Triple("lines", "bad", "lines looks like \"100-200\""),
            Triple("lines", "2-1", "lines: the end comes before the start"),
        )) {
            val error = assertFailsWith<ToolInputException> {
                tools.call("view", buildJsonObject { put("path", "text"); put(field, value) }, viewContext)
            }
            assertEquals(message, error.message)
        }
        assertEquals(List(4) { "view" to File(viewHome, "text").path }, records)
    }

    @Test fun textAcceptsZeroOpenRangesAndWrongOptionShapes() = runTest {
        File(viewHome, "text").writeText("first\nsecond\n")
        for (options in listOf("\"lines\":\" 0-2 \"", "\"lines\":\"1-\"", "\"lines\":5,\"crop\":[],\"max_px\":{}")) {
            val result = tools.call("view", args("""{"path":"~/text",$options}"""), viewContext)
            assertEquals("first\nsecond\n[lines 1-2, end of file]", result.content.single()["text"]!!.jsonPrimitive.content)
            assertEquals(args("""{"first_line":1,"last_line":2,"more":false}"""), result.structured)
        }
    }

    @Test fun imageIgnoresLinesAndKeepsNumericCoercionAndCropValues() = runTest {
        val file = File(viewHome, "image.png").apply { writeBytes(byteArrayOf(1)) }
        val images = object : ImageCodec {
            override fun render(channel: FileChannel, maxPx: Int, crop: IntArray?): RenderedImage {
                assertEquals(64, maxPx)
                assertEquals(listOf(-1, 2, 0, 4), crop!!.toList())
                return RenderedImage(byteArrayOf(1), "image/jpeg", 2, 3, 4, 5)
            }
        }
        val viewer = ReceptorTools(ReceptorProcessRunner(), { _, _, _, _ -> }, RecordingCallGrants(), images, frontHomes = frontHomes, recordInputFailure = inputFailures::add, ids = testIds())
        val result = viewer.call("view", args("""{"path":"${file.path}","max_px":"NaN","crop":" -1, 2,0,4 ","lines":"bad"}"""), viewContext)
        assertEquals("${file.path}: 4×5 cropped to -1,2,0,4, shown at 2×3", result.content[1]["text"]!!.jsonPrimitive.content)
    }
}

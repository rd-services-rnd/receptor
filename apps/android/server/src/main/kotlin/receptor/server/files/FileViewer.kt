package receptor.server.files

import kotlinx.serialization.json.JsonObject
import receptor.core.mcp.ToolRefusalText
import receptor.core.cli.CommandFailure
import receptor.core.files.ViewOutcome
import receptor.core.shared.AgentPath
import receptor.core.sandbox.SandboxSlot
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolName
import receptor.core.mcp.ToolResult
import receptor.core.mcp.ViewInput
import receptor.core.mcp.jsonObjectOf
import receptor.core.files.FrontHome
import receptor.shell.FrontHomes
import receptor.shell.FileRenderer
import receptor.shell.FileView
import receptor.shell.ImageCodec
import receptor.shell.ShownFile
import receptor.server.mcp.ReceptorTools
import receptor.server.mcp.SandboxExec
import receptor.server.mcp.Sandboxes
import receptor.server.mcp.ToolAdmission
import receptor.server.mcp.ToolAudit
import java.io.File
import java.util.Base64

class FileViewer(
    private val audit: ToolAudit,
    private val images: ImageCodec,
    private val frontHomes: FrontHomes,
    private val sandboxes: Sandboxes,
    private val sharedFiles: SharedFileCopies? = null,
) {
    suspend fun view(input: ViewInput, context: ToolContext): ToolResult {
        viewSharedOrNull(input, context)?.let { return it }
        val folders = frontHomes.getFolders(FrontHome.parse(context.principal.connectionId))
        val files = FileView(images, folders.home, folders.fileRoots)
        val asked = files.resolve(input.path)
        if (!folders.fileRoots.contains(asked)) return toOutsideRootsResult(asked.path)
        audit.sessionPhotos?.view(context.principal, asked, input)?.let { return toToolResult(it) }
        recordOrRefuse(context, asked.path)?.let { return it }
        return toToolResult(files.show(asked, input))
    }

    suspend fun viewInSandbox(slot: SandboxSlot, arguments: JsonObject, input: ViewInput, context: ToolContext, grant: String): ToolResult {
        viewSharedOrNull(input, context)?.let { return it }
        val home = sandboxes.findHome(slot) ?: return ToolResult.text(SandboxExec.UNREACHABLE.output, isError = true)
        val asked = FileView.resolve(input.path, File(home))
        recordOrRefuse(context, asked.path)?.let { return it }
        val shown = sandboxes.view(slot, arguments, grant) ?: return ToolResult.text(SandboxExec.UNREACHABLE.output, isError = true)
        return toToolResult(shown)
    }

    private suspend fun viewSharedOrNull(input: ViewInput, context: ToolContext): ToolResult? {
        val copies = sharedFiles ?: return null
        val path = AgentPath.findShared(input.path) ?: return null
        recordOrRefuse(context, input.path)?.let { return it }
        return try {
            copies.withCopy(path, context.principal.connectionId) { copy, shownPath ->
                toToolResult(FileRenderer(images).show(copy, shownPath, input))
            }
        } catch (refused: CommandFailure) {
            ToolResult.text(ToolRefusalText.build(refused), isError = true)
        }
    }

    private suspend fun recordOrRefuse(context: ToolContext, path: String): ToolResult? =
        when (val admission = audit.recordBeforeRunning(context.principal, ToolName.VIEW, path, VIEW_RECORDED)) {
            ToolAdmission.Recorded -> null
            ToolAdmission.NotRecorded -> ReceptorTools.NOT_RECORDED
            is ToolAdmission.Refused -> admission.toResult()
        }

    private fun toToolResult(shown: ShownFile): ToolResult = when (val outcome = shown.outcome) {
        is ViewOutcome.OutsideRoots -> toOutsideRootsResult(outcome.path)
        is ViewOutcome.Missing -> ToolResult.text("No such file: ${outcome.path}", isError = true)
        is ViewOutcome.Folder -> ToolResult.text("${outcome.path} is a folder. Use exec with ls.", isError = true)
        is ViewOutcome.Unreadable -> ToolResult.text("Can't read ${outcome.path} (no permission)", isError = true)
        is ViewOutcome.Undecodable -> ToolResult.text("Couldn't decode ${outcome.path} as an image", isError = true)
        is ViewOutcome.Binary -> ToolResult.text("${outcome.path} is binary (${outcome.sizeBytes} bytes). Use exec (e.g. file, xxd, sqlite3) or receptor files share.", isError = true)
        is ViewOutcome.InputRefused -> ToolResult.text(outcome.message, isError = true)
        is ViewOutcome.Image -> toImageResult(outcome, shown.bytes)
        is ViewOutcome.Text -> toTextResult(outcome, shown.bytes.toString(Charsets.UTF_8))
    }

    private fun toOutsideRootsResult(path: String) =
        ToolResult.text("Can't show $path: view only shows files in your home, your tmp folder and shared storage.", isError = true)

    private fun toImageResult(img: ViewOutcome.Image, bytes: ByteArray) = ToolResult(
        listOf(
            ToolResult.imageContent(Base64.getEncoder().encodeToString(bytes), img.mimeType),
            ToolResult.textContent("${img.path}: ${img.sourceWidth}×${img.sourceHeight}" +
                (img.crop?.let { " cropped to ${it.joinToString(",")}" } ?: "") + ", shown at ${img.width}×${img.height}"),
        ),
        structured = jsonObjectOf("width" to img.sourceWidth, "height" to img.sourceHeight, "shown_width" to img.width, "shown_height" to img.height),
    )

    private fun toTextResult(slice: ViewOutcome.Text, text: String): ToolResult {
        val note = when {
            slice.last < slice.first -> "[no lines in that range]"
            slice.more -> "[lines ${slice.first}-${slice.last}${if (slice.cut) ", cut at 16 KB" else ""}; ask for lines=\"${slice.last + 1}-${slice.last + ReceptorTools.DEFAULT_LINES}\" for more]"
            else -> "[lines ${slice.first}-${slice.last}, end of file]"
        }
        return ToolResult.text(text + note, structured = jsonObjectOf("first_line" to slice.first, "last_line" to slice.last, "more" to slice.more))
    }

    companion object {
        private const val VIEW_RECORDED = "ok"
    }
}

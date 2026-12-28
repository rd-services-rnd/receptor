package receptor.shell

import receptor.core.files.ViewOutcome
import receptor.core.mcp.ViewInput
import java.io.File

class FileView(
    images: ImageCodec,
    private val home: File?,
    private val roots: FileRoots,
    regularFiles: RegularFileOpener = RegularFileOpener.CHECK_THEN_OPEN,
) {
    private val renderer = FileRenderer(images, regularFiles)

    fun resolve(raw: String): File = resolve(raw, home)

    fun show(asked: File, input: ViewInput): ShownFile {
        val real = roots.findInside(asked) ?: return ShownFile.withoutBytes(ViewOutcome.OutsideRoots(asked.path))
        return renderer.show(real, asked.path, input)
    }

    companion object {
        fun resolve(raw: String, home: File?): File = when {
            raw.startsWith("/") -> File(raw)
            raw == "~" && home != null -> home
            raw.startsWith("~/") && home != null -> File(home, raw.substring(2))
            home != null -> File(home, raw)
            else -> File(raw)
        }
    }
}

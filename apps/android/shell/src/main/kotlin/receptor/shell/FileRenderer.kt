package receptor.shell

import receptor.core.files.ViewOutcome
import receptor.core.mcp.ViewInput
import java.io.File
import java.nio.channels.FileChannel

class ShownFile(val outcome: ViewOutcome, val bytes: ByteArray) {
    companion object {
        fun withoutBytes(outcome: ViewOutcome) = ShownFile(outcome, ByteArray(0))
    }
}

class FileRenderer(private val images: ImageCodec, private val regularFiles: RegularFileOpener = RegularFileOpener.CHECK_THEN_OPEN) {
    fun show(file: File, shownPath: String, input: ViewInput): ShownFile {
        if (!file.exists()) return ShownFile.withoutBytes(ViewOutcome.Missing(shownPath))
        if (file.isDirectory) return ShownFile.withoutBytes(ViewOutcome.Folder(shownPath))
        val opened = regularFiles.openRegular(file) ?: return ShownFile.withoutBytes(ViewOutcome.Unreadable(shownPath))
        return opened.use { showRegular(it.channel, file.extension, shownPath, input) }
    }

    private fun showRegular(channel: FileChannel, extension: String, shownPath: String, input: ViewInput): ShownFile {
        val crop = input.crop.getOrThrow()?.toIntArray()
        if (looksLikeImage(extension, channel)) {
            val img = images.render(channel, input.maxPx, crop) ?: return ShownFile.withoutBytes(ViewOutcome.Undecodable(shownPath))
            val outcome = ViewOutcome.Image(shownPath, img.mimeType, img.width, img.height, img.sourceWidth, img.sourceHeight, crop?.toList())
            return ShownFile(outcome, img.bytes)
        }
        if (!TextSlice.looksLikeText(channel)) return ShownFile.withoutBytes(ViewOutcome.Binary(shownPath, channel.size()))
        val (first, last) = input.lines.getOrThrow()
        val slice = TextSlice.read(channel, first, last, MAX_TEXT_BYTES)
        return ShownFile(ViewOutcome.Text(slice.first, slice.last, slice.more, slice.cut), slice.text.toByteArray(Charsets.UTF_8))
    }

    private fun looksLikeImage(extension: String, channel: FileChannel): Boolean {
        if (extension.lowercase() in IMAGE_EXTENSIONS) return true
        val head = channel.readHead(IMAGE_SNIFF_BYTES)
        val n = head.size
        if (n < 4) return false
        return (head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()) ||
            (head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte()) ||
            (n >= 12 && String(head, 8, 4, Charsets.US_ASCII) == "WEBP")
    }

    companion object {
        const val MAX_TEXT_BYTES = 16 * 1024
        private const val IMAGE_SNIFF_BYTES = 12
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
    }
}

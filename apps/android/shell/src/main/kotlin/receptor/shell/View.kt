package receptor.shell

import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.FileChannel

class RenderedImage(val bytes: ByteArray, val mimeType: String, val width: Int, val height: Int, val sourceWidth: Int, val sourceHeight: Int)

interface ImageCodec {
    fun render(channel: FileChannel, maxPx: Int, crop: IntArray?): RenderedImage?
}

object TextSlice {
    class Slice(val text: String, val first: Int, val last: Int, val more: Boolean, val cut: Boolean)

    fun read(channel: FileChannel, first: Int, last: Int, maxBytes: Int): Slice {
        val sb = StringBuilder()
        var line = 0
        var shownLast = first - 1
        var more = false
        var cut = false
        InputStreamReader(Channels.newInputStream(channel.position(0)), Charsets.UTF_8).buffered().let { r ->
            while (true) {
                val l = r.readLine() ?: break
                line++
                if (line < first) continue
                if (line > last) { more = true; break }
                if (sb.length + l.length + 1 > maxBytes) { cut = true; more = true; break }
                sb.append(l).append('\n')
                shownLast = line
            }
        }
        return Slice(sb.toString(), first, shownLast, more, cut)
    }

    fun looksLikeText(channel: FileChannel): Boolean {
        val head = channel.readHead(TEXT_SNIFF_BYTES)
        if (head.any { it == 0.toByte() }) return false
        val decoded = head.toString(Charsets.UTF_8)
        return decoded.count { it == '�' } <= 3
    }

    private const val TEXT_SNIFF_BYTES = 8192
}

internal fun FileChannel.readHead(maxBytes: Int): ByteArray {
    val buffer = ByteBuffer.allocate(minOf(maxBytes.toLong(), size()).toInt())
    while (buffer.hasRemaining()) {
        if (read(buffer, buffer.position().toLong()) < 0) break
    }
    return buffer.array().copyOf(buffer.position())
}

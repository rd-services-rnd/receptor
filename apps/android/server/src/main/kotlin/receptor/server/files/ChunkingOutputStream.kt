package receptor.server.files

import java.io.OutputStream

internal class ChunkingOutputStream(private val chunkBytes: Int, private val emit: (ByteArray) -> Unit) : OutputStream() {
    private val buffer = ByteArray(chunkBytes)
    private var filled = 0

    override fun write(b: Int) {
        buffer[filled++] = b.toByte()
        if (filled == chunkBytes) emitBuffer()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        var written = 0
        while (written < len) {
            val count = minOf(len - written, chunkBytes - filled)
            System.arraycopy(b, off + written, buffer, filled, count)
            filled += count
            written += count
            if (filled == chunkBytes) emitBuffer()
        }
    }

    override fun close() {
        if (filled > 0) emitBuffer()
    }

    private fun emitBuffer() {
        emit(buffer.copyOf(filled))
        filled = 0
    }
}

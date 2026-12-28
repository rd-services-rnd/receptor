package app.receptor.broker.modules

import java.nio.ByteBuffer
import java.util.zip.CRC32

internal object PngFrame {
    private val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    private const val HEADER_LENGTH = 13
    private const val HEADER_TYPE = 0x49484452
    private const val DATA_TYPE = 0x49444154
    private const val END_TYPE = 0x49454e44
    private const val TYPE_BYTES = 4
    private const val CHUNK_OVERHEAD_BYTES = 12

    fun isValid(frame: ByteArray, width: Int, height: Int, limit: Int): Boolean {
        if (frame.size !in signature.size..limit || signature.indices.any { frame[it] != signature[it] }) return false
        val bytes = ByteBuffer.wrap(frame, signature.size, frame.size - signature.size)
        val crc = CRC32()
        var hasHeader = false
        var hasData = false
        while (bytes.remaining() >= CHUNK_OVERHEAD_BYTES) {
            val length = bytes.int
            if (length < 0 || length > bytes.remaining() - 2 * TYPE_BYTES) return false
            val typeOffset = bytes.position()
            val type = bytes.int
            val dataEnd = bytes.position() + length
            if (!hasHeader) {
                if (type != HEADER_TYPE || length != HEADER_LENGTH || bytes.int != width || bytes.int != height) return false
                hasHeader = true
            } else if (type == HEADER_TYPE) return false
            bytes.position(dataEnd)
            crc.reset()
            crc.update(frame, typeOffset, TYPE_BYTES + length)
            if (bytes.int != crc.value.toInt()) return false
            if (type == DATA_TYPE && length > 0) hasData = true
            if (type == END_TYPE) return hasData && length == 0 && !bytes.hasRemaining()
        }
        return false
    }
}

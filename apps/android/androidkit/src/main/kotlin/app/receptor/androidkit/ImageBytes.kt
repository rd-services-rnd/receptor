package app.receptor.androidkit

import java.nio.ByteBuffer

private const val MAX_SOURCE_BYTES = 64L * 1024 * 1024

internal fun readImageBytes(readSize: () -> Long, readAt: (ByteBuffer, Long) -> Int): ByteBuffer? {
    val sizeBytes = readSize()
    if (sizeBytes > MAX_SOURCE_BYTES) return null
    val buffer = ByteBuffer.allocate(sizeBytes.toInt())
    while (buffer.hasRemaining()) {
        if (readAt(buffer, buffer.position().toLong()) < 0) break
    }
    buffer.flip()
    return buffer
}

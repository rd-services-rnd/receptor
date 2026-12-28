package receptor.core.socket

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

class LineTooLongException : IOException("command stream line exceeded the byte limit")

class BoundedLineReader(input: InputStream, private val maxBytes: Int) {
    private val stream = BufferedInputStream(input, BUFFER_BYTES)
    private val buffer = ByteArrayOutputStream(minOf(INITIAL_CAPACITY, maxBytes))

    fun readLine(): String? {
        buffer.reset()
        var hasBytes = false
        while (true) {
            val value = stream.read()
            if (value == END_OF_STREAM) return if (hasBytes) decodeLine() else null
            hasBytes = true
            if (value == NEWLINE) return decodeLine()
            if (buffer.size() >= maxBytes) throw LineTooLongException()
            buffer.write(value)
        }
    }

    private fun decodeLine(): String {
        val bytes = buffer.toByteArray()
        val length = if (bytes.isNotEmpty() && bytes.last() == CARRIAGE_RETURN) bytes.size - 1 else bytes.size
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, 0, length))
            .toString()
    }

    private companion object {
        const val END_OF_STREAM = -1
        const val NEWLINE = '\n'.code
        const val CARRIAGE_RETURN = '\r'.code.toByte()
        const val BUFFER_BYTES = 64 * 1024
        const val INITIAL_CAPACITY = 4 * 1024
    }
}

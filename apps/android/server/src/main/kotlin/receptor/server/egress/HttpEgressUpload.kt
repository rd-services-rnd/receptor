package receptor.server.egress

import receptor.core.net.EgressDecision
import receptor.core.net.HttpHostHeader
import receptor.core.net.HttpInspection
import receptor.core.net.HttpRequestBody
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.PushbackInputStream

internal class HttpEgressUpload(
    source: InputStream,
    initialBytes: ByteArray,
    private val host: String,
    private val port: Int,
) {
    private val input = PushbackInputStream(BufferedInputStream(source), initialBytes.size).apply { unread(initialBytes) }

    fun copyRequests(write: (ByteArray, Int) -> Unit): Boolean {
        val buffer = ByteArray(HttpHostHeader.MAX_HEADER_BYTES)
        while (true) {
            val header = readBlock(buffer) ?: return false
            if (header == 0) return true
            val request = HttpHostHeader.inspect(buffer, header) as? HttpInspection.Parsed ?: return false
            if (EgressDecision.checkHttpHost(host, port, request.hostHeader) != null) return false
            write(buffer, header)
            val complete = when (val body = request.body) {
                HttpRequestBody.None -> true
                is HttpRequestBody.FixedLength -> copyBytes(body.sizeBytes, buffer, write)
                HttpRequestBody.Chunked -> copyChunks(buffer, write)
            }
            if (!complete) return false
        }
    }

    private fun readBlock(buffer: ByteArray): Int? {
        var length = 0
        var ending = 0
        while (length < buffer.size) {
            val byte = input.read()
            if (byte < 0) return if (length == 0) 0 else null
            buffer[length++] = byte.toByte()
            ending = (ending shl Byte.SIZE_BITS) or byte
            if (ending == HEADER_END) return length
        }
        return null
    }

    private fun copyBytes(sizeBytes: Long, buffer: ByteArray, write: (ByteArray, Int) -> Unit): Boolean {
        var left = sizeBytes
        while (left > 0) {
            val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (count < 0) return false
            write(buffer, count)
            left -= count
        }
        return true
    }

    private fun copyChunks(buffer: ByteArray, write: (ByteArray, Int) -> Unit): Boolean {
        while (true) {
            val line = readLine() ?: return false
            val size = parseChunkSize(line) ?: return false
            if (size == 0L) {
                val trailers = readTrailers() ?: return false
                write(line, line.size)
                write(trailers, trailers.size)
                return true
            }
            write(line, line.size)
            if (!copyBytes(size, buffer, write)) return false
            if (input.read() != CR || input.read() != LF) return false
            write(LINE_END, LINE_END.size)
        }
    }

    private fun readLine(): ByteArray? {
        val line = ByteArrayOutputStream()
        var previous = -1
        while (line.size() < HttpHostHeader.MAX_HEADER_BYTES) {
            val byte = input.read()
            if (byte < 0 || (previous == CR && byte != LF)) return null
            line.write(byte)
            if (byte == LF) return if (previous == CR) line.toByteArray() else null
            previous = byte
        }
        return null
    }

    private fun parseChunkSize(line: ByteArray): Long? {
        val text = line.decodeToString(endIndex = line.size - LINE_END.size)
        val size = text.substringBefore(';').trimEnd(' ', '\t')
        if (size.any { it !in '0'..'9' && it !in 'A'..'F' && it !in 'a'..'f' }) return null
        if (text.any { it !in ' '..'~' && it != '\t' }) return null
        return size.toLongOrNull(radix = 16)
    }

    private fun readTrailers(): ByteArray? {
        val trailers = ByteArrayOutputStream()
        while (trailers.size() < HttpHostHeader.MAX_HEADER_BYTES) {
            val line = readLine() ?: return null
            if (trailers.size() + line.size > HttpHostHeader.MAX_HEADER_BYTES) return null
            trailers.write(line)
            if (line.contentEquals(LINE_END)) return trailers.toByteArray()
            val colon = line.indexOf(':'.code.toByte())
            if (colon <= 0) return null
            val name = line.decodeToString(endIndex = colon)
            if (!name.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' }) return null
            if (FORBIDDEN_TRAILERS.any { it.equals(name, ignoreCase = true) }) return null
        }
        return null
    }

    private companion object {
        const val CR = '\r'.code
        const val LF = '\n'.code
        const val HEADER_END = (CR shl 24) or (LF shl 16) or (CR shl 8) or LF
        val LINE_END = byteArrayOf(CR.toByte(), LF.toByte())
        val FORBIDDEN_TRAILERS = listOf("Host", "Content-Length", "Transfer-Encoding", "Upgrade")
    }
}

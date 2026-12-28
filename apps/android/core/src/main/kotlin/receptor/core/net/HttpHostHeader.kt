package receptor.core.net

sealed interface HttpInspection {
    data object NotHttp : HttpInspection

    data object NeedMore : HttpInspection

    data class Parsed(val hostHeader: String?, val body: HttpRequestBody = HttpRequestBody.None) : HttpInspection

    data object Malformed : HttpInspection
}

sealed interface HttpRequestBody {
    data object None : HttpRequestBody
    data class FixedLength(val sizeBytes: Long) : HttpRequestBody
    data object Chunked : HttpRequestBody
}

object HttpHostHeader {
    const val MAX_HEADER_BYTES = 16 * 1024
    private val HTTP_METHODS = listOf("GET ", "POST ", "PUT ", "DELETE ", "PATCH ", "HEAD ", "OPTIONS ", "TRACE ", "CONNECT ")

    fun inspect(bytes: ByteArray, length: Int = bytes.size): HttpInspection {
        if (length <= 0) return HttpInspection.NeedMore
        val prefixLen = minOf(length, MAX_METHOD_PREFIX_LEN)
        val prefix = String(bytes, 0, prefixLen, Charsets.ISO_8859_1)
        if (HTTP_METHODS.none { prefix.startsWith(it) }) inspectOtherFirstLine(bytes, length)?.let { return it }
        val text = String(bytes, 0, minOf(length, MAX_HEADER_BYTES), Charsets.ISO_8859_1)
        val end = text.indexOf("\r\n\r\n")
        if (end < 0) return if (length >= MAX_HEADER_BYTES) HttpInspection.Malformed else HttpInspection.NeedMore
        val lines = text.substring(0, end).split("\r\n")
        val requestLine = lines.firstOrNull()?.split(' ') ?: return HttpInspection.Malformed
        if (requestLine.size != 3 || requestLine[2] !in VERSIONS) return HttpInspection.Malformed
        if (!isOriginRequest(requestLine[0], requestLine[1])) return HttpInspection.Malformed
        var host: String? = null
        var sizeBytes: Long? = null
        var isChunked = false
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0 || !line.substring(0, colon).all(::isTokenChar)) return HttpInspection.Malformed
            val name = line.substring(0, colon)
            val rawValue = line.substring(colon + 1)
            if (rawValue.any { it.isISOControl() && it != '\t' }) return HttpInspection.Malformed
            val value = rawValue.trim(' ', '\t')
            when {
                name.equals("Host", ignoreCase = true) -> {
                    if (host != null) return HttpInspection.Malformed
                    host = value
                }
                name.equals("Content-Length", ignoreCase = true) -> {
                    if (sizeBytes != null || value.any { it !in '0'..'9' }) return HttpInspection.Malformed
                    sizeBytes = value.toLongOrNull() ?: return HttpInspection.Malformed
                }
                name.equals("Transfer-Encoding", ignoreCase = true) -> {
                    if (isChunked || !value.equals("chunked", ignoreCase = true) || requestLine[2] != "HTTP/1.1") return HttpInspection.Malformed
                    isChunked = true
                }
                name.equals("Upgrade", ignoreCase = true) -> return HttpInspection.Malformed
            }
        }
        val body = when {
            isChunked && sizeBytes != null -> return HttpInspection.Malformed
            isChunked -> HttpRequestBody.Chunked
            sizeBytes != null -> HttpRequestBody.FixedLength(sizeBytes)
            else -> HttpRequestBody.None
        }
        return HttpInspection.Parsed(host, body)
    }

    private fun inspectOtherFirstLine(bytes: ByteArray, length: Int): HttpInspection? {
        val text = String(bytes, 0, minOf(length, MAX_HEADER_BYTES), Charsets.ISO_8859_1)
        if (text.first() == '\r' || text.first() == '\n') return HttpInspection.Malformed
        val lineEnd = text.indexOfFirst { it == '\r' || it == '\n' }
        val line = if (lineEnd < 0) text else text.substring(0, lineEnd)
        return when {
            line.any { it < ' ' && it != '\t' } -> HttpInspection.NotHttp
            lineEnd < 0 -> if (length >= MAX_HEADER_BYTES) HttpInspection.Malformed else HttpInspection.NeedMore
            line.contains(VERSION_START, ignoreCase = true) -> null
            else -> HttpInspection.NotHttp
        }
    }

    private fun isOriginRequest(method: String, target: String): Boolean =
        method.isNotEmpty() && method.all(::isTokenChar) && method != "CONNECT" && target.all { it in '!'..'~' } &&
            (target.startsWith('/') || (method == "OPTIONS" && target == "*"))

    private fun isTokenChar(char: Char): Boolean =
        char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "!#$%&'*+-.^_`|~"

    private const val VERSION_START = "HTTP/"
    private val VERSIONS = setOf("HTTP/1.0", "HTTP/1.1")

    private const val MAX_METHOD_PREFIX_LEN = 8
}

package receptor.core.net

import kotlin.test.Test
import kotlin.test.assertEquals

class HttpHostHeaderTest {
    @Test fun extractsSingleHostHeaderCaseInsensitively() {
        val req = "GET /zen HTTP/1.1\r\nhost: api.github.com\r\nUser-Agent: curl\r\n\r\n".toByteArray()
        assertEquals(HttpInspection.Parsed("api.github.com"), HttpHostHeader.inspect(req))
    }

    @Test fun waitsForIncompleteHeaderBlockAndRejectsDuplicateHostHeaders() {
        val partial = "GET / HTTP/1.1\r\nHost: example.com\r\n".toByteArray()
        assertEquals(HttpInspection.NeedMore, HttpHostHeader.inspect(partial))

        val duplicate = "GET / HTTP/1.1\r\nHost: example.com\r\nHost: evil.com\r\n\r\n".toByteArray()
        assertEquals(HttpInspection.Malformed, HttpHostHeader.inspect(duplicate))
    }

    @Test fun refusesAmbiguousBodyLengthsAndProtocolSwitches() {
        val start = "POST / HTTP/1.1\r\nHost: example.test\r\n"
        val ambiguousHeaders = listOf(
            "Content-Length: 4\r\nContent-Length: 8",
            "Content-Length: 4\r\nTransfer-Encoding: chunked",
            "Content-Length : 4",
            "Upgrade: websocket",
        )
        for (header in ambiguousHeaders) {
            assertEquals(HttpInspection.Malformed, HttpHostHeader.inspect((start + header + "\r\n\r\n").encodeToByteArray()))
        }
    }

    @Test fun anyMethodIsReadAsHttpAndItsHostIsFound() {
        for (method in listOf("PROPFIND", "QUERY", "get", "X-DROP")) {
            val request = "$method / HTTP/1.1\r\nHost: other.example\r\n\r\n".toByteArray()
            for (length in 1 until request.size) assertEquals(HttpInspection.NeedMore, HttpHostHeader.inspect(request, length), "$method $length")
            assertEquals(HttpInspection.Parsed("other.example"), HttpHostHeader.inspect(request))
        }
    }

    @Test fun requestsAServerMightStillAcceptAreMalformedNotUnknown() {
        listOf(
            "\r\nGET / HTTP/1.1\r\nHost: other.example\r\n\r\n",
            "\nGET / HTTP/1.1\r\nHost: other.example\r\n\r\n",
            " GET / HTTP/1.1\r\nHost: other.example\r\n\r\n",
            "FOO\t/ HTTP/1.1\r\nHost: other.example\r\n\r\n",
            "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n",
            "FOO /" + "a".repeat(HttpHostHeader.MAX_HEADER_BYTES),
        ).forEach { assertEquals(HttpInspection.Malformed, HttpHostHeader.inspect(it.toByteArray()), it.take(40)) }
    }

    @Test fun otherProtocolsAreNotHttp() {
        for (start in listOf("EHLO client.example\r\n", "*1\r\n", "\u0000\u0000\u0000\u0008", "\u0010\u000cMQTT")) {
            assertEquals(HttpInspection.NotHttp, HttpHostHeader.inspect(start.toByteArray()), start)
        }
    }

    @Test fun missingHostReturnsNullAndNonHttpIsNotHttp() {
        val noHost = "GET / HTTP/1.1\r\nAccept: */*\r\n\r\n".toByteArray()
        assertEquals(HttpInspection.Parsed(null), HttpHostHeader.inspect(noHost))

        val ssh = "SSH-2.0-OpenSSH_9.0\r\n".toByteArray()
        assertEquals(HttpInspection.NotHttp, HttpHostHeader.inspect(ssh))
    }
}

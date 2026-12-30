package receptor.core.gateway

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GatewayInputTest {
    private val failures = mutableListOf<String>()
    private val id = "0123456789abcdef0123456789abcdef"

    private fun parse(text: String) = GatewayInput.parse(text, failures::add)

    @Test fun `a request frame keeps its id, body and only the forwarded headers`() {
        val input = parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","headers":{"Authorization":"Bearer abc","Accept":"application/json","Cookie":"c=1","X-Forwarded-Host":"evil.example"},"body":"{}"}""")
        val request = assertIs<GatewayInput.Request>(input)
        assertEquals(id, request.id)
        assertEquals(GatewayBody.Text("{}"), request.body)
        assertEquals(mapOf("authorization" to "Bearer abc", "accept" to "application/json"), request.headers)
        assertEquals("Bearer abc", request.header("AUTHORIZATION"))
        assertNull(request.header("Cookie"))
    }

    @Test fun `a request frame carries its method, path and decoded query`() {
        val input = parse("""{"t":"req","id":"$id","method":"GET","path":"/authorize?client_id=a%20b&state=s&state=t&empty","headers":{},"body":""}""")
        val request = assertIs<GatewayInput.Request>(input)
        assertEquals("GET" to "/authorize", request.method to request.path)
        assertEquals(mapOf("client_id" to "a b", "state" to "s", "empty" to ""), request.query)
    }

    @Test fun `a request frame with a bad method, path or query is invalid`() {
        for ((method, path) in listOf("DELETE" to "/mcp", "POST" to "mcp", "POST" to "https://evil.example/mcp", "GET" to "/a#b", "GET" to "/authorize?x=%zz")) {
            assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"$method","path":"$path","headers":{},"body":""}"""), "$method $path")
        }
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","path":"/mcp","headers":{},"body":""}"""))
    }

    @Test fun `a request frame can be a PUT`() {
        val request = assertIs<GatewayInput.Request>(parse("""{"t":"req","id":"$id","method":"PUT","path":"/u/token/a.txt","headers":{"Content-Length":"3"},"body":""}"""))
        assertEquals("PUT" to "/u/token/a.txt", request.method to request.path)
        assertEquals("3", request.header("content-length"))
    }

    @Test fun `a request that names a body of bytes waits for that body, which then completes it as those bytes`() {
        val awaiting = assertIs<GatewayInput.AwaitsBody>(parse("""{"t":"req","id":"$id","method":"POST","path":"/u/t","headers":{},"body":"","bodyBytes":6}"""))
        assertEquals(6, awaiting.bodyBytes)
        assertEquals("POST" to "/u/t", awaiting.head.method to awaiting.head.path)
        val bytes = byteArrayOf(0, 1, -1, 127, -128, 10)
        val request = assertNotNull(awaiting.complete(GatewayInput.Body(id, bytes)))
        assertEquals(GatewayBody.Binary(bytes), request.body)
        assertEquals(bytes.toList(), request.body.toBytes().toList())
        assertEquals(6L, request.body.sizeBytes)
    }

    @Test fun `a body completes only the request it was sent for, and only at the length the request named`() {
        val awaiting = assertIs<GatewayInput.AwaitsBody>(parse("""{"t":"req","id":"$id","method":"PUT","path":"/u/t","headers":{},"body":"","bodyBytes":3}"""))
        assertNull(awaiting.complete(GatewayInput.Body("f".repeat(32), byteArrayOf(1, 2, 3))))
        assertNull(awaiting.complete(GatewayInput.Body(id, byteArrayOf(1, 2))))
        assertNull(awaiting.complete(GatewayInput.Body(id, byteArrayOf(1, 2, 3, 4))))
    }

    @Test fun `a text body counts its UTF-8 bytes`() {
        val request = assertIs<GatewayInput.Request>(parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","headers":{},"body":"é€"}"""))
        assertEquals(5L, request.body.sizeBytes)
        assertEquals("é€", request.body.toText())
    }

    @Test fun `a byte count that is missing, mistyped, out of range or beside a text body is invalid`() {
        val tooLarge = GatewayInput.MAX_FRAME_BYTES
        for ((body, count) in listOf("" to "0", "" to "-1", "" to "1.5", "" to "\"6\"", "" to "null", "" to "true", "" to "$tooLarge", "text" to "6")) {
            assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"POST","path":"/u/t","headers":{},"body":"$body","bodyBytes":$count}"""), "$body $count")
        }
    }

    @Test fun `a binary frame is a request body for the request id in its header, whatever its length`() {
        val bytes = byteArrayOf(9, 8, 7)
        assertEquals(GatewayInput.Body(id, bytes), GatewayInput.parseBinary(GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REQUEST_BODY, id, bytes), failures::add))
        assertEquals(GatewayInput.Body(id, ByteArray(0)), GatewayInput.parseBinary(GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REQUEST_BODY, id, ByteArray(0)), failures::add))
        assertEquals(emptyList(), failures)
    }

    @Test fun `a binary frame that is a reply body, has no full header or has an unknown kind is invalid and recorded`() {
        val whole = GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REQUEST_BODY, id, byteArrayOf(1))
        val replyBody = GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REPLY_BODY, id, byteArrayOf(1))
        val unknown = whole.copyOf().also { it[0] = 9 }
        for (bytes in listOf(replyBody, ByteArray(0), whole.copyOf(GatewayBinaryFrame.HEADER_BYTES - 1), unknown)) {
            assertEquals(GatewayInput.Invalid, GatewayInput.parseBinary(bytes, failures::add))
        }
        assertEquals(List(4) { "Invalid gateway frame" }, failures)
    }

    @Test fun `a binary frame over the frame cap is invalid and recorded`() {
        val frame = ByteArray(GatewayInput.MAX_FRAME_BYTES + 1).also { it[0] = GatewayBinaryFrame.Kind.REQUEST_BODY.code.toByte() }
        assertEquals(GatewayInput.Invalid, GatewayInput.parseBinary(frame, failures::add))
        assertEquals(listOf("Gateway frame too large"), failures)
    }

    @Test fun `a route frame carries the routing prefix of the phone's tokens`() {
        val prefix = "0123456789ab.${"c".repeat(32)}."
        assertEquals(GatewayInput.Route(GatewayRoute.parse(prefix)!!), parse("""{"t":"route","prefix":"$prefix"}"""))
        assertEquals(GatewayInput.Route(GatewayRoute.parse(prefix)!!, reportsReady = true), parse("""{"t":"route","prefix":"$prefix","connectionReady":true}"""))
        for (bad in listOf("", "0123456789ab.", "0123456789ab.${"c".repeat(32)}", "0123456789AB.${"c".repeat(32)}.", "../${"c".repeat(40)}.")) {
            assertEquals(GatewayInput.Invalid, parse("""{"t":"route","prefix":"$bad"}"""), bad)
        }
        assertEquals(GatewayInput.Invalid, parse("""{"t":"route"}"""))
        assertEquals(GatewayInput.Invalid, parse("""{"t":"route","prefix":7}"""))
    }

    @Test fun `an owner frame says whether an account owns this phone`() {
        assertEquals(GatewayInput.Owner(isLinked = false), parse("""{"t":"owner","linked":false}"""))
        assertEquals(GatewayInput.Owner(isLinked = true), parse("""{"t":"owner","linked":true}"""))
        assertEquals(emptyList(), failures)
    }

    @Test fun `an owner frame names the account of a linked phone when the relay knows it`() {
        val account = GatewayAccount.parse("owner@example.com")
        assertEquals(GatewayInput.Owner(isLinked = true, account), parse("""{"t":"owner","linked":true,"account":"owner@example.com"}"""))
        assertEquals(GatewayInput.Owner(isLinked = false), parse("""{"t":"owner","linked":false,"account":"owner@example.com"}"""))
        for (unreadable in listOf("\"\"", "\"owner\"", "\"a\u202e@example.com\"", "7", "null", "{}")) {
            assertEquals(GatewayInput.Owner(isLinked = true), parse("""{"t":"owner","linked":true,"account":$unreadable}"""), unreadable)
        }
        assertEquals(emptyList(), failures)
    }

    @Test fun `an owner frame whose linked field is missing or not true or false is invalid and recorded`() {
        val bad = listOf(
            """{"t":"owner"}""", """{"t":"owner","linked":"false"}""", """{"t":"owner","linked":0}""",
            """{"t":"owner","linked":null}""", """{"t":"owner","linked":{}}""", """{"t":"owner","linked":[true]}""",
        )
        for (frame in bad) assertEquals(GatewayInput.Invalid, parse(frame), frame)
        assertEquals(List(bad.size) { "Invalid gateway frame" }, failures)
    }

    @Test fun `a cancel frame names its request`() {
        assertEquals(GatewayInput.Cancel(id), parse("""{"t":"cancel","id":"$id"}"""))
    }

    @Test fun `an owner frame with a field the phone doesn't know still says whether an account owns this phone`() {
        for (extra in listOf(""""plan":"plus"""", """"plan":7""", """"plan":null""", """"plan":{"linked":false}""", """"plan":[true]""")) {
            assertEquals(GatewayInput.Owner(isLinked = true), parse("""{"t":"owner","linked":true,$extra}"""), extra)
        }
        assertEquals(emptyList(), failures)
    }

    @Test fun `a frame of a type the phone does not act on is ignored without a failure`() {
        for (text in listOf("""{"t":"teleport","id":"$id"}""", """{"t":"head","id":"$id"}""", "{}")) {
            assertEquals(GatewayInput.Ignored, parse(text), text)
        }
        assertEquals(emptyList(), failures)
    }

    @Test fun `text that is not a JSON object is invalid and recorded without its content`() {
        for (text in listOf("not json", "[]", "null", "1")) {
            assertEquals(GatewayInput.Invalid, parse(text), text)
        }
        assertEquals(List(4) { "Invalid gateway frame" }, failures)
    }

    @Test fun `a frame with a bad id is invalid`() {
        for (bad in listOf("", "short", id.uppercase(), "$id/x", "../$id")) {
            assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$bad","method":"POST","path":"/mcp","headers":{},"body":""}"""), bad)
            assertEquals(GatewayInput.Invalid, parse("""{"t":"cancel","id":"$bad"}"""), bad)
        }
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":7,"method":"POST","path":"/mcp","headers":{},"body":""}"""))
        assertEquals(GatewayInput.Invalid, parse("""{"t":"cancel"}"""))
        assertEquals(setOf("Invalid gateway frame"), failures.toSet())
    }

    @Test fun `a request frame with a missing or mistyped field is invalid`() {
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","headers":{}}"""))
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","body":""}"""))
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","headers":[],"body":""}"""))
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","headers":{"accept":{"x":1}},"body":""}"""))
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","headers":{},"body":{}}"""))
    }

    @Test fun `an oversize frame is invalid and recorded without its content`() {
        val body = "x".repeat(GatewayInput.MAX_FRAME_BYTES)
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","headers":{},"body":"$body"}"""))
        assertEquals(listOf("Gateway frame too large"), failures)
    }

    @Test fun `a frame whose size is counted in bytes, not characters, is still refused`() {
        val body = "é".repeat(GatewayInput.MAX_FRAME_BYTES / 2)
        assertEquals(GatewayInput.Invalid, parse("""{"t":"req","id":"$id","method":"POST","path":"/mcp","headers":{},"body":"$body"}"""))
    }

    @Test fun `a credit frame carries a request id and a number of bytes from one to a window`() {
        assertEquals(GatewayInput.Credit(id, 1), parse("""{"t":"credit","id":"$id","bytes":1}"""))
        assertEquals(GatewayInput.Credit(id, GatewayReply.REPLY_WINDOW_BYTES), parse("""{"t":"credit","id":"$id","bytes":${GatewayReply.REPLY_WINDOW_BYTES}}"""))
        assertEquals(GatewayInput.Credit(id, 4096), parse("""{"t":"credit","id":"$id","bytes":4096,"extra":true}"""))
        assertEquals(emptyList(), failures)
    }

    @Test fun `a credit frame with no id, a bad id or a byte count that is not a whole number from one to a window is invalid and recorded`() {
        val window = GatewayReply.REPLY_WINDOW_BYTES
        val bad = listOf(
            """{"t":"credit","bytes":1}""", """{"t":"credit","id":"short","bytes":1}""", """{"t":"credit","id":"$id"}""",
            """{"t":"credit","id":"$id","bytes":0}""", """{"t":"credit","id":"$id","bytes":-5}""", """{"t":"credit","id":"$id","bytes":${window + 1}}""",
            """{"t":"credit","id":"$id","bytes":1.5}""", """{"t":"credit","id":"$id","bytes":"4096"}""", """{"t":"credit","id":"$id","bytes":null}""",
            """{"t":"credit","id":"$id","bytes":99999999999999999999}""",
        )
        for (frame in bad) assertEquals(GatewayInput.Invalid, parse(frame), frame)
        assertEquals(List(bad.size) { "Invalid gateway frame" }, failures)
    }
}

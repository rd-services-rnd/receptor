package receptor.server.hosted

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.gateway.GatewayBody
import receptor.core.gateway.GatewayInput
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GatewayLinkBodyTest {
    private val home: File = Files.createTempDirectory("receptor-gateway-bodies").toFile()
    private val scope = CoroutineScope(Dispatchers.IO)
    private val failures = mutableListOf<String>()
    private val link = buildTestGatewayLink(home, scope, recordFailure = failures::add)
    private val phone = EnrolledPhone.parse("0123456789ab") {}
    private val sent = Channel<GatewayFrame>(Channel.UNLIMITED)
    private val send: suspend (GatewayFrame) -> Unit = { sent.send(it) }

    @Test fun `malformed approval records only a stable failure and leaves sign-in refused`() = runBlocking {
        val headers = mapOf(receptor.core.gateway.GatewayApproval.HEADER to "{broken")
        link.start(GatewayInput.Request(id(1), "GET", "/authorize", emptyMap(), headers, GatewayBody.Text("")), phone, send)
        val head = withTimeout(5_000) { sent.receive() as GatewayFrame.Text }
        assertEquals(400, ReceptorJson.parseToJsonElement(head.text).jsonObject.getValue("status").jsonPrimitive.int)
        assertEquals(listOf("Invalid gateway approval"), failures)
    }

    @AfterTest fun clean() {
        scope.cancel()
        home.deleteRecursively()
    }

    private fun id(n: Int) = n.toString().padStart(32, '0')

    private fun awaiting(n: Int, bodyBytes: Int = 3) =
        GatewayInput.AwaitsBody(GatewayInput.Request(id(n), "PUT", "/u/t/x", emptyMap(), emptyMap(), GatewayBody.Text("")), bodyBytes)

    private fun hold(n: Int, bodyBytes: Int = 3) = link.holdUntilBody(awaiting(n, bodyBytes), send)

    private fun start(n: Int, size: Int) = link.startWithBody(GatewayInput.Body(id(n), ByteArray(size)), phone, send)

    private fun awaitRefusals(vararg requests: Int) = runBlocking {
        val frames = withTimeout(5_000) { List(3 * requests.size) { ReceptorJson.parseToJsonElement((sent.receive() as GatewayFrame.Text).text).jsonObject } }
        val byRequest = frames.groupBy { it.getValue("id").jsonPrimitive.content }
        assertEquals(requests.map(::id).toSet(), byRequest.keys)
        byRequest.values.forEach { replies ->
            assertEquals(listOf("head", "chunk", "end"), replies.map { it.getValue("t").jsonPrimitive.content })
            assertEquals(503, replies.first().getValue("status").jsonPrimitive.int)
            assertNull(replies.last()["failed"])
        }
    }

    private fun assertNothingElseSent() = assertTrue(sent.tryReceive().isFailure)

    @Test fun `only sixteen requests wait for a body at once, and the next is refused, recorded and answered 503`() {
        for (n in 1..16) hold(n)
        assertEquals(emptyList(), failures)
        assertNothingElseSent()
        hold(17)
        assertEquals(listOf("Gateway requests awaiting a body are full"), failures)
        awaitRefusals(17)
        assertNothingElseSent()
    }

    @Test fun `a request id that already waits is recorded and answered 503, and neither announcement is kept`() {
        hold(1, bodyBytes = 3)
        hold(1, bodyBytes = 9)
        assertEquals(listOf("Gateway request id reused"), failures)
        awaitRefusals(1)
        start(1, 9)
        assertEquals(listOf("Gateway request id reused", "Gateway body arrived for no request"), failures)
        awaitRefusals(1)
        assertNothingElseSent()
    }

    @Test fun `a body for no waiting request is recorded and its request answered 503`() {
        start(1, 3)
        assertEquals(listOf("Gateway body arrived for no request"), failures)
        awaitRefusals(1)
        assertNothingElseSent()
    }

    @Test fun `a body of the wrong length is recorded, starts nothing and answers its request 503`() {
        hold(2)
        start(2, 4)
        assertEquals(listOf("Gateway body didn't match its request"), failures)
        awaitRefusals(2)
        assertNothingElseSent()
    }

    @Test fun `a body of the right length starts its request and is not refused`() {
        hold(1)
        start(1, 3)
        assertEquals(emptyList(), failures)
        val head = runBlocking { withTimeout(5_000) { ReceptorJson.parseToJsonElement((sent.receive() as GatewayFrame.Text).text).jsonObject } }
        assertEquals(id(1), head.getValue("id").jsonPrimitive.content)
        assertTrue(head.getValue("status").jsonPrimitive.int != 503)
    }

    @Test fun `cancelling every request clears the ones waiting for a body`() {
        hold(1)
        hold(2)
        link.cancelAll()
        start(1, 3)
        start(2, 3)
        assertEquals(List(2) { "Gateway body arrived for no request" }, failures)
        awaitRefusals(1, 2)
    }
}

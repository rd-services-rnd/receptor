package receptor.core.gateway

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GatewayBinaryFrameTest {
    private val id = "0123456789abcdef0123456789abcdef"
    private val payload = ByteArray(300) { (it * 7).toByte() }

    @Test fun `a frame is the kind byte, the sixteen bytes of the request id and then the payload`() {
        val frame = GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REPLY_BODY, id, payload)
        assertEquals(GatewayBinaryFrame.HEADER_BYTES + payload.size, frame.size)
        val header = frame.copyOf(GatewayBinaryFrame.HEADER_BYTES).map { it.toInt() and 0xff }
        assertEquals(listOf(2, 0x01, 0x23, 0x45, 0x67, 0x89, 0xab, 0xcd, 0xef, 0x01, 0x23, 0x45, 0x67, 0x89, 0xab, 0xcd, 0xef), header)
        assertEquals(payload.toList(), frame.copyOfRange(GatewayBinaryFrame.HEADER_BYTES, frame.size).toList())
    }

    @Test fun `a frame parses back to its kind, id and payload`() {
        for (kind in GatewayBinaryFrame.Kind.entries) {
            val parsed = assertNotNull(GatewayBinaryFrame.parse(GatewayBinaryFrame.build(kind, id, payload)))
            assertEquals(kind, parsed.kind)
            assertEquals(id, parsed.id)
            assertEquals(payload.toList(), parsed.payload.toList())
        }
    }

    @Test fun `an id with leading zero bytes keeps them`() {
        val zeros = "00000000000000000000000000000001"
        assertEquals(zeros, GatewayBinaryFrame.parse(GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REQUEST_BODY, zeros, ByteArray(0)))?.id)
    }

    @Test fun `bytes with no full header or an unknown kind are not a frame`() {
        val whole = GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REQUEST_BODY, id, payload)
        assertNull(GatewayBinaryFrame.parse(ByteArray(0)))
        assertNull(GatewayBinaryFrame.parse(whole.copyOf(GatewayBinaryFrame.HEADER_BYTES - 1)))
        for (code in listOf(0, 3, 255)) assertNull(GatewayBinaryFrame.parse(whole.copyOf().also { it[0] = code.toByte() }), "kind $code")
        assertEquals(0, GatewayBinaryFrame.parse(whole.copyOf(GatewayBinaryFrame.HEADER_BYTES))?.payload?.size)
    }

    @Test fun `a frame can only be built for a lowercase hex request id of thirty-two characters`() {
        for (bad in listOf("", "0123", id.uppercase(), id + "0", "g".repeat(32))) {
            assertFailsWith<IllegalArgumentException> { GatewayBinaryFrame.build(GatewayBinaryFrame.Kind.REPLY_BODY, bad, payload) }
        }
    }
}

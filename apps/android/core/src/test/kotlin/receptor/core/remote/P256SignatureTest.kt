package receptor.core.remote

import java.math.BigInteger
import java.util.Base64
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class P256SignatureTest {
    private val hex = HexFormat.of()

    private fun toDerHex(r: BigInteger, s: BigInteger) = hex.formatHex(P256Signature.parseRaw(P256TestSigner.toRaw(r, s)).toDer())

    @Test fun `r and s become a DER sequence of two minimal integers`() {
        assertEquals("3006020101020101", toDerHex(BigInteger.ONE, BigInteger.ONE))
        assertEquals("30080202010002027fff", toDerHex(BigInteger.valueOf(0x100), BigInteger.valueOf(0x7fff)))
    }

    @Test fun `an integer whose top bit is set gets a leading zero byte so it stays positive`() {
        val high = BigInteger.ONE.shiftLeft(255)
        assertEquals("3027022100" + "80" + "00".repeat(31) + "02020080", toDerHex(high, BigInteger.valueOf(0x80)))
    }

    @Test fun `the largest r and the largest low s convert`() {
        val r = P256.ORDER - BigInteger.ONE
        val der = hex.parseHex(toDerHex(r, P256.HALF_ORDER))
        assertEquals(0x30, der[0].toInt())
        assertEquals(der.size - 2, der[1].toInt())
        assertEquals("022100" + r.toString(16), hex.formatHex(der.copyOfRange(2, 37)))
        assertEquals("0220" + P256.HALF_ORDER.toString(16), hex.formatHex(der.copyOfRange(37, der.size)))
    }

    @Test fun `r or s of zero, at or above the curve order, or a high s is refused`() {
        val bad = listOf(
            BigInteger.ZERO to BigInteger.ONE,
            BigInteger.ONE to BigInteger.ZERO,
            P256.ORDER to BigInteger.ONE,
            BigInteger.ONE to P256.ORDER,
            BigInteger.ONE to P256.HALF_ORDER + BigInteger.ONE,
            BigInteger.ONE to P256.ORDER - BigInteger.ONE,
        )
        for ((r, s) in bad) assertFailsWith<IllegalArgumentException>("$r $s") { P256Signature.parseRaw(P256TestSigner.toRaw(r, s)) }
        assertFailsWith<IllegalArgumentException> { P256Signature.parseRaw(ByteArray(64) { 0xff.toByte() }) }
    }

    @Test fun `a raw signature that is not exactly 64 bytes is refused`() {
        for (size in listOf(0, 1, 63, 65, 72)) {
            assertFailsWith<IllegalArgumentException>(size.toString()) { P256Signature.parseRaw(ByteArray(size) { 1 }) }
        }
    }

    @Test fun `a raw signature is read from 86 base64url characters with no padding, and from nothing else`() {
        val text = "A".repeat(85) + "Q"
        assertContentEquals(Base64.getUrlDecoder().decode(text), P256.findRawSignature(text))
        assertEquals(P256.RAW_SIGNATURE_BYTES, P256.findRawSignature(text)?.size)
        val bad = listOf(null, "", text.dropLast(1), text + "A", text.dropLast(1) + "=", text.dropLast(1) + "B", text.dropLast(1) + "+", "$text\n", "A".repeat(86).replace("AA", "A/"))
        for (candidate in bad) assertNull(P256.findRawSignature(candidate), candidate.toString())
    }
}

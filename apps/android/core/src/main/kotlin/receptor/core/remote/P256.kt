package receptor.core.remote

import java.math.BigInteger
import java.util.Base64
import java.util.HexFormat

object P256 {
    const val KEY_ALGORITHM = "EC"
    const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
    const val COORDINATE_BYTES = 32
    const val RAW_SIGNATURE_BYTES = 2 * COORDINATE_BYTES
    private const val UNCOMPRESSED_POINT_TAG: Byte = 0x04
    private val SPKI_HEADER = HexFormat.of().parseHex("3059301306072a8648ce3d020106082a8648ce3d030107034200")
    private val SPKI_PREFIX = SPKI_HEADER + UNCOMPRESSED_POINT_TAG
    val SPKI_BYTES = SPKI_PREFIX.size + 2 * COORDINATE_BYTES
    val ORDER = BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16)
    val HALF_ORDER: BigInteger = ORDER.shiftRight(1)
    private val PRIME = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
    private val B = BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16)
    private val THREE = BigInteger.valueOf(3)
    private val RAW_SIGNATURE_BASE64URL_SHAPE = Regex("^[A-Za-z0-9_-]{85}[AQgw]$")

    fun findRawSignature(base64Url: String?): ByteArray? =
        base64Url?.takeIf(RAW_SIGNATURE_BASE64URL_SHAPE::matches)?.let(Base64.getUrlDecoder()::decode)

    fun isSpkiOfUncompressedPointOnCurve(spki: ByteArray): Boolean {
        if (spki.size != SPKI_BYTES || !spki.copyOf(SPKI_PREFIX.size).contentEquals(SPKI_PREFIX)) return false
        val x = BigInteger(1, spki.copyOfRange(SPKI_PREFIX.size, SPKI_PREFIX.size + COORDINATE_BYTES))
        val y = BigInteger(1, spki.copyOfRange(SPKI_PREFIX.size + COORDINATE_BYTES, SPKI_BYTES))
        return isOnCurve(x, y)
    }

    private fun isOnCurve(x: BigInteger, y: BigInteger): Boolean {
        if (x >= PRIME || y >= PRIME) return false
        return y.pow(2).mod(PRIME) == x.pow(3).subtract(x.multiply(THREE)).add(B).mod(PRIME)
    }
}

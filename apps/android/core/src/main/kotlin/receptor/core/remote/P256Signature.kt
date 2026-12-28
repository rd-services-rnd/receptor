package receptor.core.remote

import java.math.BigInteger

class P256Signature private constructor(private val r: BigInteger, private val s: BigInteger) {
    fun toDer(): ByteArray {
        val body = toDerInteger(r) + toDerInteger(s)
        return byteArrayOf(DER_SEQUENCE, body.size.toByte()) + body
    }

    companion object {
        private const val DER_SEQUENCE: Byte = 0x30
        private const val DER_INTEGER: Byte = 0x02

        fun parseRaw(raw: ByteArray): P256Signature {
            require(raw.size == P256.RAW_SIGNATURE_BYTES) { "P-256 signature is not r and s of 32 bytes each" }
            val r = BigInteger(1, raw.copyOfRange(0, P256.COORDINATE_BYTES))
            val s = BigInteger(1, raw.copyOfRange(P256.COORDINATE_BYTES, P256.RAW_SIGNATURE_BYTES))
            require(r.signum() > 0 && r < P256.ORDER) { "P-256 signature r out of range" }
            require(s.signum() > 0 && s <= P256.HALF_ORDER) { "P-256 signature s out of range or not low" }
            return P256Signature(r, s)
        }

        private fun toDerInteger(value: BigInteger): ByteArray {
            val minimal = value.toByteArray()
            return byteArrayOf(DER_INTEGER, minimal.size.toByte()) + minimal
        }
    }
}

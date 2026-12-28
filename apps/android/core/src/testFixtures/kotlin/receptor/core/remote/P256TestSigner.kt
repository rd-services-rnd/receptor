package receptor.core.remote

import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayGrant
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

object P256TestSigner {
    private const val CURVE_NAME = "secp256r1"

    fun newKeyPair(): KeyPair = newKeyPairGenerator().generateKeyPair()

    fun newKeyPairGenerator(): KeyPairGenerator =
        KeyPairGenerator.getInstance(P256.KEY_ALGORITHM).apply { initialize(ECGenParameterSpec(CURVE_NAME)) }

    fun toBuiltInText(pair: KeyPair): String = Base64.getEncoder().encodeToString(pair.public.encoded)

    fun sign(pair: KeyPair, phoneId: RelayPhoneId, seq: Long, narrowing: RemoteNarrowing): SignedNarrowing =
        SignedNarrowing(seq, narrowing, signRaw(pair.private, NarrowStatement.build(phoneId, seq, narrowing)))

    fun signEnrol(pair: KeyPair, challenge: String, grant: GatewayGrant, account: GatewayAccount): ByteArray =
        signRaw(pair.private, EnrolStatement.build(challenge, grant, account))

    fun signRaw(key: PrivateKey, statement: ByteArray): ByteArray {
        val der = Signature.getInstance(P256.SIGNATURE_ALGORITHM).run {
            initSign(key)
            update(statement)
            sign()
        }
        val (r, s) = readDerIntegers(der)
        return toRaw(r, if (s > P256.HALF_ORDER) P256.ORDER - s else s)
    }

    fun toHighS(raw: ByteArray): ByteArray {
        val r = BigInteger(1, raw.copyOfRange(0, P256.COORDINATE_BYTES))
        val s = BigInteger(1, raw.copyOfRange(P256.COORDINATE_BYTES, P256.RAW_SIGNATURE_BYTES))
        return toRaw(r, P256.ORDER - s)
    }

    fun toRaw(r: BigInteger, s: BigInteger): ByteArray = toFixedWidth(r) + toFixedWidth(s)

    private fun toFixedWidth(value: BigInteger): ByteArray {
        val magnitude = value.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
        return ByteArray(P256.COORDINATE_BYTES - magnitude.size) + magnitude
    }

    private fun readDerIntegers(der: ByteArray): Pair<BigInteger, BigInteger> {
        val rLength = der[3].toInt()
        val r = BigInteger(1, der.copyOfRange(4, 4 + rLength))
        val sStart = 4 + rLength + 2
        val s = BigInteger(1, der.copyOfRange(sStart, sStart + der[sStart - 1].toInt()))
        return r to s
    }
}

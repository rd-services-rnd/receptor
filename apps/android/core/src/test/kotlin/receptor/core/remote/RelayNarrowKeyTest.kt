package receptor.core.remote

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RelayNarrowKeyTest {
    private val vector = RelayNarrowTestVector
    private val statement = vector.STATEMENT.toByteArray(Charsets.UTF_8)
    private val signature = Base64.getUrlDecoder().decode(vector.SIGNATURE)
    private val spki = Base64.getDecoder().decode(vector.PUBLIC_KEY)
    private val key = assertIs<RelayNarrowKey.BuiltIn>(RelayNarrowKey.parse(vector.PUBLIC_KEY))

    private fun toText(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    private fun spkiOf(algorithm: String, curve: String? = null): String {
        val generator = KeyPairGenerator.getInstance(algorithm).apply { curve?.let { initialize(ECGenParameterSpec(it)) } }
        return toText(generator.generateKeyPair().public.encoded)
    }

    @Test fun `the shared test key reads as a built-in key and verifies the relay's WebCrypto signature`() {
        assertEquals(vector.STATEMENT, NarrowStatement.build(vector.PHONE, vector.SEQ, vector.NARROWING).toString(Charsets.UTF_8))
        assertTrue(key.isSignedBy(statement, signature))
    }

    @Test fun `the shared signature verifies on no other statement and with no other key`() {
        assertFalse(key.isSignedBy(NarrowStatement.build(vector.PHONE, vector.SEQ + 1, vector.NARROWING), signature))
        val other = assertIs<RelayNarrowKey.BuiltIn>(RelayNarrowKey.parse(P256TestSigner.toBuiltInText(P256TestSigner.newKeyPair())))
        assertFalse(other.isSignedBy(statement, signature))
    }

    @Test fun `the high-S twin of a good signature is refused although the curve maths accepts it`() {
        val highS = P256TestSigner.toHighS(signature)
        val publicKey = KeyFactory.getInstance(P256.KEY_ALGORITHM).generatePublic(X509EncodedKeySpec(spki))
        assertTrue(Signature.getInstance("SHA256withECDSAinP1363Format").run { initVerify(publicKey); update(statement); verify(highS) })
        assertFalse(key.isSignedBy(statement, highS))
    }

    @Test fun `a signature that is not exactly 64 bytes is refused`() {
        for (size in listOf(0, 32, 63, 65, 70, 72)) {
            assertFalse(key.isSignedBy(statement, signature.copyOf(size)), size.toString())
        }
    }

    @Test fun `a built-in key is read only as an uncompressed P-256 point in SPKI base64`() {
        assertEquals(RelayNarrowKey.NotBuiltIn, RelayNarrowKey.parse(""))
        val compressedHeader = HexFormat.of().parseHex("3039301306072a8648ce3d020106082a8648ce3d030107032200")
        val x = spki.copyOfRange(27, 59)
        val compressed = compressedHeader + byteArrayOf((2 + (spki.last().toInt() and 1)).toByte()) + x
        val offCurve = spki.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        val hybrid = spki.copyOf().also { it[26] = 0x06 }
        val texts = listOf(
            " ", "not a key", spkiOf("EC", "secp384r1"), spkiOf("Ed25519"), toText(compressed), toText(offCurve), toText(hybrid),
            vector.PUBLIC_KEY.drop(4), "${vector.PUBLIC_KEY}\n", vector.PUBLIC_KEY.dropLast(2), vector.PUBLIC_KEY.replace("w==", "x=="),
            vector.PUBLIC_KEY.replace("MFkwEwYHKoZIzj0CAQYI", "MFkwEwYHKoZIzj0CAQYJ"),
        )
        for (text in texts) assertEquals(RelayNarrowKey.Unreadable, RelayNarrowKey.parse(text), text)
    }
}

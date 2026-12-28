package receptor.core.remote

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.NoSuchAlgorithmException
import java.security.PublicKey
import java.security.Signature
import java.security.spec.InvalidKeySpecException
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

sealed interface RelayNarrowKey {
    class BuiltIn internal constructor(private val key: PublicKey) : RelayNarrowKey {
        fun isSignedBy(statement: ByteArray, signature: ByteArray): Boolean {
            val der = try {
                P256Signature.parseRaw(signature).toDer()
            } catch (_: IllegalArgumentException) {
                return false
            }
            return try {
                Signature.getInstance(P256.SIGNATURE_ALGORITHM).run {
                    initVerify(key)
                    update(statement)
                    verify(der)
                }
            } catch (_: GeneralSecurityException) {
                false
            }
        }
    }

    data object NotBuiltIn : RelayNarrowKey

    data object Unreadable : RelayNarrowKey

    data object NoVerifier : RelayNarrowKey

    companion object {
        private val SHAPE = Regex("^[A-Za-z0-9+/]{121}[AQgw]==$")

        fun parse(builtIn: String): RelayNarrowKey {
            if (builtIn.isEmpty()) return NotBuiltIn
            if (!SHAPE.matches(builtIn)) return Unreadable
            val spki = Base64.getDecoder().decode(builtIn)
            if (!P256.isSpkiOfUncompressedPointOnCurve(spki)) return Unreadable
            val key = try {
                KeyFactory.getInstance(P256.KEY_ALGORITHM).generatePublic(X509EncodedKeySpec(spki))
            } catch (_: NoSuchAlgorithmException) {
                return NoVerifier
            } catch (_: InvalidKeySpecException) {
                return Unreadable
            }
            return if (canVerifyWith(key)) BuiltIn(key) else NoVerifier
        }

        private fun canVerifyWith(key: PublicKey): Boolean = try {
            Signature.getInstance(P256.SIGNATURE_ALGORITHM).initVerify(key)
            true
        } catch (_: GeneralSecurityException) {
            false
        }
    }
}

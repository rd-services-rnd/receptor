package receptor.core.auth

import kotlinx.serialization.Serializable
import receptor.core.FailureRecorder
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class RefreshReplay(
    val successorAccessHash: String,
    val successorRefreshHash: String,
    val sealedReply: String,
) {
    class Reply(val accessToken: String, val refreshToken: String)

    fun open(usedRefreshToken: String, recordInputFailure: FailureRecorder): Reply? {
        val ciphertext = try {
            Base64.getDecoder().decode(sealedReply)
        } catch (_: IllegalArgumentException) {
            recordInputFailure("Invalid refresh replay encoding")
            return null
        }
        if (ciphertext.size < TAG_BITS / Byte.SIZE_BITS) {
            recordInputFailure(INVALID_CIPHERTEXT)
            return null
        }
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, usedRefreshToken).doFinal(ciphertext)
        } catch (_: AEADBadTagException) {
            recordInputFailure(INVALID_CIPHERTEXT)
            return null
        }
        val (access, refresh) = String(plain, Charsets.UTF_8).split(SEPARATOR).takeIf { it.size == 2 } ?: return null
        return Reply(access, refresh)
    }

    companion object {
        private const val INVALID_CIPHERTEXT = "Invalid refresh replay ciphertext"
        private const val KEY_PURPOSE = "receptor refresh replay"
        private const val SEPARATOR = "\n"
        private const val TAG_BITS = 128
        private val ONE_MESSAGE_PER_KEY_NONCE = ByteArray(12)

        fun seal(usedRefreshToken: String, successorAccessHash: String, successorRefreshHash: String, reply: Reply): RefreshReplay {
            val plain = (reply.accessToken + SEPARATOR + reply.refreshToken).toByteArray(Charsets.UTF_8)
            val sealed = Base64.getEncoder().encodeToString(cipher(Cipher.ENCRYPT_MODE, usedRefreshToken).doFinal(plain))
            return RefreshReplay(successorAccessHash, successorRefreshHash, sealed)
        }

        private fun cipher(mode: Int, usedRefreshToken: String): Cipher {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(usedRefreshToken.toByteArray(Charsets.UTF_8), "HmacSHA256")) }
            val key = SecretKeySpec(mac.doFinal(KEY_PURPOSE.toByteArray(Charsets.UTF_8)), "AES")
            return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG_BITS, ONE_MESSAGE_PER_KEY_NONCE)) }
        }
    }
}

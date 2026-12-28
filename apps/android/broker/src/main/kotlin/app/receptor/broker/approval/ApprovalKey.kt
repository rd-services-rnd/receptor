package app.receptor.broker.approval

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import app.receptor.broker.BrokerLog
import receptor.core.sha256
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

object ApprovalKey {
    private const val ALIAS = "receptor-approval"

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun create() {
        val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        gen.initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .setInvalidatedByBiometricEnrollment(true)
            .build())
        gen.generateKeyPair()
    }

    fun findOrCreateSigner(): Signature? {
        repeat(2) { attempt ->
            try {
                val ks = store()
                if (!ks.containsAlias(ALIAS)) create()
                val key = ks.getKey(ALIAS, null) as PrivateKey
                return Signature.getInstance("SHA256withECDSA").apply { initSign(key) }
            } catch (e: KeyPermanentlyInvalidatedException) {
                BrokerLog.recordEvent("Approval key invalidated")
                store().deleteEntry(ALIAS)
            } catch (e: Exception) {
                BrokerLog.recordFailure("Approval signature setup failed")
                if (attempt == 1) return null
                BrokerLog.runOrLetRecorderHandleFailure("Approval key cleanup failed") { store().deleteEntry(ALIAS) }
            }
        }
        return null
    }

    fun verify(payload: ByteArray, signature: ByteArray): Boolean = try {
        val cert = store().getCertificate(ALIAS) ?: return false
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(cert.publicKey)
            update(payload)
            verify(signature)
        }
    } catch (e: Exception) {
        BrokerLog.recordFailure("Approval signature verification failed")
        false
    }

    fun payload(requestId: String, connectionId: String, action: String, createdAt: Long): ByteArray =
        sha256("receptor-approval-v1\n$requestId\n$connectionId\n$createdAt\n$action".toByteArray())

    fun short(signature: ByteArray) = Base64.getEncoder().encodeToString(signature).take(16)
}

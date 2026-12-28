package app.receptor.module.pin

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
import receptor.core.screen.SavedPin
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

internal object PinSeal {
    private const val KEY = "receptor_module_pin"
    private const val DEVICE_KEYSTORE = "AndroidKeyStore"
    private const val ENCODING = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun seal(target: String, pin: SavedPin): String {
        val cipher = Cipher.getInstance(ENCODING).apply {
            init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            updateAAD(target.toByteArray())
        }
        val digits = pin.revealDigitsToSealOrType().toByteArray()
        try {
            return Base64.encodeToString(cipher.iv + cipher.doFinal(digits), Base64.NO_WRAP)
        } finally {
            digits.fill(0)
        }
    }

    fun unseal(target: String, sealed: String): SavedPin {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        require(bytes.size > IV_BYTES + TAG_BITS / Byte.SIZE_BITS)
        val key = checkNotNull(readKey())
        val cipher = Cipher.getInstance(ENCODING).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            updateAAD(target.toByteArray())
        }
        val plaintext = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        try {
            return requireNotNull(SavedPin.find(plaintext.decodeToString(throwOnInvalidSequence = true)))
        } finally {
            plaintext.fill(0)
        }
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey = readKey() ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, DEVICE_KEYSTORE).run {
        init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        generateKey().also(::requireHardware)
    }

    private fun readKey(): SecretKey? = KeyStore.getInstance(DEVICE_KEYSTORE).apply { load(null) }
        .getKey(KEY, null)?.let { (it as SecretKey).also(::requireHardware) }

    private fun requireHardware(key: SecretKey) {
        val factory = SecretKeyFactory.getInstance(key.algorithm, DEVICE_KEYSTORE)
        val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
        check(info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
            info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX)
    }
}

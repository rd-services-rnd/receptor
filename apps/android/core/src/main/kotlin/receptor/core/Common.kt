package receptor.core

import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.Base64

val ReceptorJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

object Exit {
    const val OK = 0
    const val FAILED = 1
    const val USAGE = 2
    const val UNAVAILABLE = 69
    const val SOFTWARE = 70
    const val RETRY_LATER = 75
    const val DENIED = 77
    const val TIMEOUT = 124
}

fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

fun sha256Hex(text: String): String = sha256(text.toByteArray()).toHex()

fun sha256B64Url(text: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(text.toByteArray(Charsets.US_ASCII)))

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

fun secretEquals(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

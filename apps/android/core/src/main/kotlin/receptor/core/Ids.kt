package receptor.core

import java.util.Base64

class Ids(private val fillBytes: (ByteArray) -> Unit, private val nextInt: (Int) -> Int) {
    fun token(bytes: Int = 32): String {
        val b = ByteArray(bytes)
        fillBytes(b)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }

    fun below(bound: Int): Int = nextInt(bound)

    fun short(length: Int = SHORT_LENGTH): String {
        return buildString { repeat(length) { append(SHORT_ALPHABET[nextInt(SHORT_ALPHABET.length)]) } }
    }

    companion object {
        private const val SHORT_LENGTH = 6
        private const val SHORT_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"

        fun isShort(value: String): Boolean = value.length == SHORT_LENGTH && value.all { it in SHORT_ALPHABET }
    }
}

package receptor.core.modules

object CertificateDigest {
    private val hexPattern = Regex("^[0-9a-f]{64}$")

    fun isValidHex(value: String): Boolean = hexPattern.matches(value)

    fun parseHex(hex: String): ByteArray {
        require(isValidHex(hex)) { "Expected 64 lower-case hex characters" }
        return ByteArray(32) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    fun shorten(hex: String): String {
        require(isValidHex(hex)) { "Expected 64 lower-case hex characters" }
        val upper = hex.uppercase()
        return "${upper.substring(0, 4)}:${upper.substring(4, 8)} … ${upper.substring(56, 60)}:${upper.substring(60, 64)}"
    }

    fun matchesPinnedSigners(
        pinnedDigests: Set<String>,
        currentDigests: Set<String>,
        hasSigningCertificate: (ByteArray) -> Boolean,
    ): Boolean =
        pinnedDigests.isNotEmpty() &&
            currentDigests == pinnedDigests &&
            pinnedDigests.all { isValidHex(it) && hasSigningCertificate(parseHex(it)) }
}

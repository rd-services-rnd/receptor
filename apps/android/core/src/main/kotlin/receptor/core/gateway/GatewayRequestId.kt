package receptor.core.gateway

internal object GatewayRequestId {
    const val BYTES = 16
    const val HEX_CHARS_PER_BYTE = 2
    const val HEX_LENGTH = BYTES * HEX_CHARS_PER_BYTE
    private val FORMAT = Regex("^[0-9a-f]{$HEX_LENGTH}$")

    fun isWellFormed(text: String): Boolean = FORMAT.matches(text)
}

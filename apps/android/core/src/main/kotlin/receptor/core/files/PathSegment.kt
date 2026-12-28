package receptor.core.files

internal object PathSegment {
    private const val ESCAPE = '%'
    private const val HEX_RADIX = 16
    private const val BYTE_MASK = 0xff
    private const val ESCAPE_DIGITS = 2

    fun encode(text: String): String = buildString {
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            val value = byte.toInt() and BYTE_MASK
            if (isUnreserved(value)) append(value.toChar()) else append(ESCAPE).append(value.toString(HEX_RADIX).uppercase().padStart(ESCAPE_DIGITS, '0'))
        }
    }

    private fun isUnreserved(value: Int): Boolean =
        value in 'A'.code..'Z'.code || value in 'a'.code..'z'.code || value in '0'.code..'9'.code || value.toChar() in "-._~"
}

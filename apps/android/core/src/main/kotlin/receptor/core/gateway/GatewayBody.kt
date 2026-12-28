package receptor.core.gateway

sealed interface GatewayBody {
    val sizeBytes: Long

    fun toText(): String

    fun toBytes(): ByteArray

    data class Text(val value: String) : GatewayBody {
        override val sizeBytes: Long get() = countUtf8Bytes(value)

        override fun toText(): String = value

        override fun toBytes(): ByteArray = value.toByteArray(Charsets.UTF_8)
    }

    class Binary(private val bytes: ByteArray) : GatewayBody {
        override val sizeBytes: Long get() = bytes.size.toLong()

        override fun toText(): String = String(bytes, Charsets.UTF_8)

        override fun toBytes(): ByteArray = bytes.copyOf()

        override fun equals(other: Any?): Boolean = other is Binary && bytes.contentEquals(other.bytes)

        override fun hashCode(): Int = bytes.contentHashCode()
    }
}

internal fun countUtf8Bytes(text: String): Long = text.sumOf { c ->
    when {
        c.code < 0x80 -> 1L
        c.code < 0x800 || c.isSurrogate() -> 2L
        else -> 3L
    }
}

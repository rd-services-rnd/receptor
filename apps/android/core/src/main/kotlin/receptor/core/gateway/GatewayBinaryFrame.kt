package receptor.core.gateway

class GatewayBinaryFrame(val kind: Kind, val id: String, val payload: ByteArray) {
    enum class Kind(val code: Int) {
        REQUEST_BODY(1),
        REPLY_BODY(2),
        ;

        companion object {
            fun find(code: Int): Kind? = entries.firstOrNull { it.code == code }
        }
    }

    companion object {
        const val HEADER_BYTES = 1 + GatewayRequestId.BYTES
        private const val HEX_CHARS_PER_BYTE = GatewayRequestId.HEX_CHARS_PER_BYTE
        private const val HEX_RADIX = 16
        private const val BYTE_MASK = 0xff

        fun build(kind: Kind, id: String, payload: ByteArray): ByteArray {
            require(GatewayRequestId.isWellFormed(id)) { "a request id is ${GatewayRequestId.HEX_LENGTH} lowercase hex characters" }
            val frame = ByteArray(HEADER_BYTES + payload.size)
            frame[0] = kind.code.toByte()
            for (i in 0 until GatewayRequestId.BYTES) frame[1 + i] = id.substring(i * HEX_CHARS_PER_BYTE, (i + 1) * HEX_CHARS_PER_BYTE).toInt(HEX_RADIX).toByte()
            System.arraycopy(payload, 0, frame, HEADER_BYTES, payload.size)
            return frame
        }

        fun parse(bytes: ByteArray): GatewayBinaryFrame? {
            if (bytes.size < HEADER_BYTES) return null
            val kind = Kind.find(bytes[0].toInt() and BYTE_MASK) ?: return null
            val id = buildString { for (i in 1..GatewayRequestId.BYTES) append((bytes[i].toInt() and BYTE_MASK).toString(HEX_RADIX).padStart(HEX_CHARS_PER_BYTE, '0')) }
            return GatewayBinaryFrame(kind, id, bytes.copyOfRange(HEADER_BYTES, bytes.size))
        }
    }
}

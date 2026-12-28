package receptor.core.net

sealed interface TlsInspection {
    data object NotTls : TlsInspection

    data object NeedMore : TlsInspection

    data class Parsed(val serverName: String?, val hidesServerName: Boolean = false) : TlsInspection

    data object Malformed : TlsInspection
}

object TlsClientHello {
    const val MAX_INSPECT_BYTES = 16 * 1024
    private const val RECORD_HEADER_BYTES = 5
    private const val HANDSHAKE_CONTENT_TYPE = 0x16
    private val RECORD_CONTENT_TYPES = 0x14..0x18
    private const val TLS_MAJOR_VERSION = 0x03
    private const val CLIENT_HELLO_TYPE = 0x01
    private const val HANDSHAKE_HEADER_BYTES = 4
    private const val MAX_RECORD_PAYLOAD = 16 * 1024
    private const val EXT_SERVER_NAME = 0x0000
    private const val EXT_ENCRYPTED_CLIENT_HELLO = 0xfe0d
    private const val NAME_TYPE_HOST = 0x00

    fun inspect(bytes: ByteArray, length: Int = bytes.size): TlsInspection {
        if (length <= 0) return TlsInspection.NeedMore
        if (u8(bytes, 0) !in RECORD_CONTENT_TYPES) return TlsInspection.NotTls
        if (length < 2) return TlsInspection.NeedMore
        if (u8(bytes, 0) != HANDSHAKE_CONTENT_TYPE && u8(bytes, 1) != TLS_MAJOR_VERSION) return TlsInspection.NotTls
        val handshake = mutableListOf<Byte>()
        var offset = 0
        var expectedHandshakeLength: Int? = null
        while (offset < length) {
            if (length - offset < RECORD_HEADER_BYTES) return TlsInspection.NeedMore
            if (u8(bytes, offset) != HANDSHAKE_CONTENT_TYPE || u8(bytes, offset + 1) != TLS_MAJOR_VERSION) {
                return TlsInspection.Malformed
            }
            val recordLen = u16(bytes, offset + 3)
            if (recordLen == 0 || recordLen > MAX_RECORD_PAYLOAD) return TlsInspection.Malformed
            val payloadStart = offset + RECORD_HEADER_BYTES
            val available = minOf(recordLen, length - payloadStart)
            for (i in 0 until available) handshake.add(bytes[payloadStart + i])
            if (expectedHandshakeLength == null && handshake.size >= HANDSHAKE_HEADER_BYTES) {
                if ((handshake[0].toInt() and 0xff) != CLIENT_HELLO_TYPE) return TlsInspection.Malformed
                expectedHandshakeLength = ((handshake[1].toInt() and 0xff) shl 16) or
                    ((handshake[2].toInt() and 0xff) shl 8) or
                    (handshake[3].toInt() and 0xff)
                if (expectedHandshakeLength > MAX_INSPECT_BYTES) return TlsInspection.Malformed
            }
            if (expectedHandshakeLength != null && handshake.size >= HANDSHAKE_HEADER_BYTES + expectedHandshakeLength) {
                val message = ByteArray(HANDSHAKE_HEADER_BYTES + expectedHandshakeLength) { handshake[it] }
                return parseClientHello(message)
            }
            if (available < recordLen) {
                return if (length >= MAX_INSPECT_BYTES) TlsInspection.Malformed else TlsInspection.NeedMore
            }
            offset = payloadStart + recordLen
            if (offset >= MAX_INSPECT_BYTES) return TlsInspection.Malformed
        }
        return if (length >= MAX_INSPECT_BYTES) TlsInspection.Malformed else TlsInspection.NeedMore
    }

    private fun parseClientHello(msg: ByteArray): TlsInspection {
        var pos = HANDSHAKE_HEADER_BYTES + 2 + 32
        if (pos >= msg.size) return TlsInspection.Malformed
        val sessionIdLen = u8(msg, pos)
        pos += 1 + sessionIdLen
        if (pos + 2 > msg.size) return TlsInspection.Malformed
        val cipherSuitesLen = u16(msg, pos)
        if (cipherSuitesLen == 0 || cipherSuitesLen % 2 != 0) return TlsInspection.Malformed
        pos += 2 + cipherSuitesLen
        if (pos >= msg.size) return TlsInspection.Malformed
        val compressionLen = u8(msg, pos)
        if (compressionLen == 0) return TlsInspection.Malformed
        pos += 1 + compressionLen
        if (pos == msg.size) return TlsInspection.Parsed(null)
        if (pos + 2 > msg.size) return TlsInspection.Malformed
        val extensionsLen = u16(msg, pos)
        pos += 2
        val extensionsEnd = pos + extensionsLen
        if (extensionsEnd > msg.size) return TlsInspection.Malformed
        var named: TlsInspection.Parsed? = null
        var hidesServerName = false
        while (pos < extensionsEnd) {
            if (pos + 4 > extensionsEnd) return TlsInspection.Malformed
            val extType = u16(msg, pos)
            val extLen = u16(msg, pos + 2)
            pos += 4
            if (pos + extLen > extensionsEnd) return TlsInspection.Malformed
            if (extType == EXT_ENCRYPTED_CLIENT_HELLO) hidesServerName = true
            if (extType == EXT_SERVER_NAME) {
                if (named != null) return TlsInspection.Malformed
                named = parseServerNameExtension(msg, pos, pos + extLen) ?: return TlsInspection.Malformed
            }
            pos += extLen
        }
        return TlsInspection.Parsed(named?.serverName, hidesServerName)
    }

    private fun parseServerNameExtension(msg: ByteArray, start: Int, end: Int): TlsInspection.Parsed? {
        if (start + 2 > end) return null
        val listLen = u16(msg, start)
        var pos = start + 2
        val listEnd = pos + listLen
        if (listEnd > end) return null
        var found: String? = null
        while (pos < listEnd) {
            if (pos + 3 > listEnd) return null
            val nameType = u8(msg, pos)
            val nameLen = u16(msg, pos + 1)
            pos += 3
            if (pos + nameLen > listEnd) return null
            if (nameType == NAME_TYPE_HOST) {
                if (nameLen == 0 || found != null) return null
                found = String(msg, pos, nameLen, Charsets.US_ASCII)
            }
            pos += nameLen
        }
        return TlsInspection.Parsed(found)
    }

    private fun u8(bytes: ByteArray, index: Int): Int = bytes[index].toInt() and 0xff

    private fun u16(bytes: ByteArray, index: Int): Int = (u8(bytes, index) shl 8) or u8(bytes, index + 1)
}

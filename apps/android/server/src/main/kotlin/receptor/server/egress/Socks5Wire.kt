package receptor.server.egress

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress

internal sealed interface Socks5Request {
    data class Connect(val host: String, val port: Int) : Socks5Request

    data class Refuse(val replyCode: Int) : Socks5Request

    data object Malformed : Socks5Request
}

internal object Socks5Wire {
    const val VERSION = 0x05
    const val AUTH_NONE = 0x00
    const val AUTH_NO_ACCEPTABLE = 0xFF
    const val CMD_CONNECT = 0x01
    const val ATYP_IPV4 = 0x01
    const val ATYP_DOMAIN = 0x03
    const val ATYP_IPV6 = 0x04

    const val REPLY_SUCCEEDED = 0x00
    const val REPLY_GENERAL_FAILURE = 0x01
    const val REPLY_NOT_ALLOWED = 0x02
    const val REPLY_HOST_UNREACHABLE = 0x04
    const val REPLY_CONNECTION_REFUSED = 0x05
    const val REPLY_COMMAND_NOT_SUPPORTED = 0x07
    const val REPLY_ADDRESS_NOT_SUPPORTED = 0x08

    fun negotiateNoAuth(input: InputStream, output: OutputStream): Boolean {
        val ver = readByteOrNull(input) ?: return false
        if (ver != VERSION) return false
        val methodCount = readByteOrNull(input) ?: return false
        if (methodCount <= 0) return false
        val methods = readExactOrNull(input, methodCount) ?: return false
        val supportsNone = methods.any { (it.toInt() and 0xFF) == AUTH_NONE }
        if (!supportsNone) {
            output.write(byteArrayOf(VERSION.toByte(), AUTH_NO_ACCEPTABLE.toByte()))
            output.flush()
            return false
        }
        output.write(byteArrayOf(VERSION.toByte(), AUTH_NONE.toByte()))
        output.flush()
        return true
    }

    fun readRequest(input: InputStream): Socks5Request {
        val header = readExactOrNull(input, 4) ?: return Socks5Request.Malformed
        val ver = header[0].toInt() and 0xFF
        val cmd = header[1].toInt() and 0xFF
        val rsv = header[2].toInt() and 0xFF
        val atyp = header[3].toInt() and 0xFF
        if (ver != VERSION || rsv != 0x00) return Socks5Request.Malformed
        val host = when (atyp) {
            ATYP_IPV4 -> {
                val bytes = readExactOrNull(input, 4) ?: return Socks5Request.Malformed
                InetAddress.getByAddress(bytes).hostAddress ?: return Socks5Request.Malformed
            }
            ATYP_DOMAIN -> {
                val len = readByteOrNull(input) ?: return Socks5Request.Malformed
                if (len <= 0) return Socks5Request.Malformed
                val bytes = readExactOrNull(input, len) ?: return Socks5Request.Malformed
                String(bytes, Charsets.US_ASCII)
            }
            ATYP_IPV6 -> {
                val bytes = readExactOrNull(input, 16) ?: return Socks5Request.Malformed
                InetAddress.getByAddress(bytes).hostAddress ?: return Socks5Request.Malformed
            }
            else -> return Socks5Request.Refuse(REPLY_ADDRESS_NOT_SUPPORTED)
        }
        val portBytes = readExactOrNull(input, 2) ?: return Socks5Request.Malformed
        val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
        if (cmd != CMD_CONNECT) return Socks5Request.Refuse(REPLY_COMMAND_NOT_SUPPORTED)
        if (port !in 1..65535) return Socks5Request.Refuse(REPLY_NOT_ALLOWED)
        return Socks5Request.Connect(host, port)
    }

    fun writeReply(output: OutputStream, code: Int) {
        output.write(
            byteArrayOf(
                VERSION.toByte(),
                code.toByte(),
                0x00,
                ATYP_IPV4.toByte(),
                0x00,
                0x00,
                0x00,
                0x00,
                0x00,
                0x00,
            ),
        )
        output.flush()
    }

    private fun readByteOrNull(input: InputStream): Int? {
        val value = input.read()
        return if (value < 0) null else value and 0xFF
    }

    private fun readExactOrNull(input: InputStream, size: Int): ByteArray? {
        val buffer = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val read = input.read(buffer, offset, size - offset)
            if (read < 0) return null
            offset += read
        }
        return buffer
    }

    fun readExact(input: InputStream, size: Int): ByteArray =
        readExactOrNull(input, size) ?: throw EOFException("unexpected end of SOCKS5 stream")
}

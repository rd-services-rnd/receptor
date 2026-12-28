package receptor.core.net

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

class TlsClientHelloTest {
    private val encryptedHello = byteArrayOf(0xfe.toByte(), 0x0d, 0x00, 0x03, 0x00, 0x01, 0x02)

    private fun buildClientHelloPayload(sni: String?, before: ByteArray = ByteArray(0), after: ByteArray = ByteArray(0)): ByteArray {
        val extensions = ByteArrayOutputStream()
        extensions.write(before)
        if (sni != null) {
            val hostBytes = sni.toByteArray(Charsets.US_ASCII)
            val entryLen = 1 + 2 + hostBytes.size
            val extLen = 2 + entryLen
            extensions.write(0x00); extensions.write(0x00)
            extensions.write(extLen ushr 8); extensions.write(extLen and 0xff)
            extensions.write(entryLen ushr 8); extensions.write(entryLen and 0xff)
            extensions.write(0x00)
            extensions.write(hostBytes.size ushr 8); extensions.write(hostBytes.size and 0xff)
            extensions.write(hostBytes)
        }
        extensions.write(after)
        val extBytes = extensions.toByteArray()
        val body = ByteArrayOutputStream()
        body.write(0x03); body.write(0x03)
        body.write(ByteArray(32))
        body.write(0)
        body.write(0x00); body.write(0x02); body.write(0x13); body.write(0x01)
        body.write(1); body.write(0)
        if (extBytes.isNotEmpty()) {
            body.write(extBytes.size ushr 8); body.write(extBytes.size and 0xff)
            body.write(extBytes)
        }
        val bodyBytes = body.toByteArray()
        val msg = ByteArrayOutputStream()
        msg.write(0x01)
        msg.write((bodyBytes.size ushr 16) and 0xff)
        msg.write((bodyBytes.size ushr 8) and 0xff)
        msg.write(bodyBytes.size and 0xff)
        msg.write(bodyBytes)
        return msg.toByteArray()
    }

    private fun wrapInRecords(payload: ByteArray, chunkSize: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = 0
        while (pos < payload.size) {
            val len = minOf(chunkSize, payload.size - pos)
            out.write(0x16); out.write(0x03); out.write(0x01)
            out.write(len ushr 8); out.write(len and 0xff)
            out.write(payload, pos, len)
            pos += len
        }
        return out.toByteArray()
    }

    @Test fun singleRecordClientHelloExtractsSni() {
        val record = wrapInRecords(buildClientHelloPayload("api.github.com"), 1024)
        assertEquals(TlsInspection.Parsed("api.github.com"), TlsClientHello.inspect(record))
    }

    @Test fun clientHelloSplitAcrossMultipleTlsRecordsStillExtractsSni() {
        val records = wrapInRecords(buildClientHelloPayload("en.wikipedia.org"), 17)
        assertEquals(TlsInspection.Parsed("en.wikipedia.org"), TlsClientHello.inspect(records))
        assertEquals(TlsInspection.NeedMore, TlsClientHello.inspect(records, records.size - 5))
    }

    @Test fun clientHelloWithoutSniParsesAsNullServerName() {
        val record = wrapInRecords(buildClientHelloPayload(null), 1024)
        assertEquals(TlsInspection.Parsed(null), TlsClientHello.inspect(record))
    }

    @Test fun aHelloThatHidesItsRealNameIsMarkedWhereverTheExtensionIs() {
        val expected = TlsInspection.Parsed("api.github.com", hidesServerName = true)
        val before = buildClientHelloPayload("api.github.com", before = encryptedHello)
        val after = buildClientHelloPayload("api.github.com", after = encryptedHello)
        assertEquals(expected, TlsClientHello.inspect(wrapInRecords(before, 1024)))
        assertEquals(expected, TlsClientHello.inspect(wrapInRecords(after, 17)))
        assertEquals(TlsInspection.Parsed(null, hidesServerName = true), TlsClientHello.inspect(wrapInRecords(buildClientHelloPayload(null, after = encryptedHello), 1024)))
    }

    @Test fun aHelloThatNamesTwoServersFailsClosed() {
        val second = byteArrayOf(0x00, 0x00, 0x00, 0x06, 0x00, 0x04, 0x00, 0x00, 0x01, 'a'.code.toByte())
        assertEquals(TlsInspection.Malformed, TlsClientHello.inspect(wrapInRecords(buildClientHelloPayload("api.github.com", after = second), 1024)))
    }

    @Test fun aRecordThatCouldComeBeforeAHelloFailsClosed() {
        val hello = wrapInRecords(buildClientHelloPayload("other.example"), 1024)
        val alert = byteArrayOf(0x15, 0x03, 0x01, 0x00, 0x02, 0x01, 0x00)
        assertEquals(TlsInspection.Malformed, TlsClientHello.inspect(alert + hello))
        assertEquals(TlsInspection.Malformed, TlsClientHello.inspect(hello.copyOf().also { it[1] = 0x02 }))
        assertEquals(TlsInspection.NeedMore, TlsClientHello.inspect(alert, 1))
        assertEquals(TlsInspection.NotTls, TlsClientHello.inspect(byteArrayOf(0x15, 0x01, 0x00)))
    }

    @Test fun plainHttpIsNotTlsAndMalformedHandshakeFailsClosed() {
        assertEquals(TlsInspection.NotTls, TlsClientHello.inspect("GET / HTTP/1.1\r\n".toByteArray()))
        val badType = byteArrayOf(0x16, 0x03, 0x01, 0x00, 0x04, 0x02, 0x00, 0x00, 0x00)
        assertEquals(TlsInspection.Malformed, TlsClientHello.inspect(badType))
    }
}

package receptor.core.wire

import java.io.ByteArrayInputStream
import java.nio.charset.CharacterCodingException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import receptor.core.socket.BoundedLineReader
import receptor.core.socket.LineTooLongException

class BoundedLineReaderTest {
    @Test fun readsLinesUpToTheExactByteLimitAndStopsAtEof() {
        val data = "abcde\nfghij\r\nkl".toByteArray(Charsets.UTF_8)
        val reader = BoundedLineReader(ByteArrayInputStream(data), maxBytes = 6)
        assertEquals("abcde", reader.readLine())
        assertEquals("fghij", reader.readLine())
        assertEquals("kl", reader.readLine())
        assertNull(reader.readLine())
    }

    @Test fun refusesALineOverTheByteLimitBeforeReadingFurther() {
        val reader = BoundedLineReader(ByteArrayInputStream("123456\n".toByteArray(Charsets.UTF_8)), maxBytes = 5)
        assertFailsWith<LineTooLongException> { reader.readLine() }
    }

    @Test fun countsUtf8BytesRatherThanCharacters() {
        val threeBytes = "€"
        val reader = BoundedLineReader(ByteArrayInputStream("$threeBytes$threeBytes\n".toByteArray(Charsets.UTF_8)), maxBytes = 5)
        assertFailsWith<LineTooLongException> { reader.readLine() }
    }

    @Test fun refusesInvalidUtf8Bytes() {
        val reader = BoundedLineReader(ByteArrayInputStream(byteArrayOf(0xFF.toByte(), '\n'.code.toByte())), maxBytes = 16)
        assertFailsWith<CharacterCodingException> { reader.readLine() }
    }
}

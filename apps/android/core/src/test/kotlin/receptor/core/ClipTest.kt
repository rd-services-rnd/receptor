package receptor.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipTest {
    private fun clipEdges(bytes: ByteArray, limit: Int): String {
        val head = bytes.copyOfRange(0, Clip.headSize(limit))
        val tail = bytes.copyOfRange(bytes.size - Clip.tailSize(limit), bytes.size)
        return Clip.join(head, tail, (bytes.size - head.size - tail.size).toLong())
    }

    @Test fun keepsHeadAndTail() {
        val text = "START" + "x".repeat(10_000) + "END"
        val clipped = clipEdges(text.toByteArray(), 1000)
        assertTrue(clipped.startsWith("START")); assertTrue(clipped.endsWith("END"))
        assertTrue(clipped.length < 1200)
    }

    @Test fun `head and tail sizes add up to the limit`() {
        assertEquals(375, Clip.headSize(1000))
        assertEquals(1000, Clip.headSize(1000) + Clip.tailSize(1000))
    }

    @Test fun `join drops incomplete multibyte characters from both edges`() {
        for (character in listOf("é", "€", "😀")) {
            val bytes = character.toByteArray(Charsets.UTF_8)
            for (partialSize in 1 until bytes.size) {
                val head = "head".toByteArray() + bytes.copyOfRange(0, partialSize)
                val tail = bytes.copyOfRange(partialSize, bytes.size) + "tail".toByteArray()
                assertEquals(
                    "head\n…[7 bytes cut; full output in output_path]…\ntail",
                    Clip.join(head, tail, 7),
                )
            }
        }
    }

    @Test fun neverSplitsUtf8() {
        val text = "é".repeat(5000)
        assertFalse(clipEdges(text.toByteArray(), 999).contains('�'))
    }
}

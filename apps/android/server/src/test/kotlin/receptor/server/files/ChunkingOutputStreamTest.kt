package receptor.server.files

import kotlin.test.Test
import kotlin.test.assertEquals

class ChunkingOutputStreamTest {
    private fun run(chunkBytes: Int, write: ChunkingOutputStream.() -> Unit): List<List<Int>> {
        val chunks = mutableListOf<List<Int>>()
        ChunkingOutputStream(chunkBytes) { chunks += it.map { b -> b.toInt() } }.use(write)
        return chunks
    }

    @Test fun `bytes are cut into chunks of the size and the rest comes out at close`() {
        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7)), run(3) { write(byteArrayOf(1, 2, 3, 4, 5, 6, 7)) })
    }

    @Test fun `writes of any size add up to the same chunks`() {
        assertEquals(listOf(listOf(1, 2, 3, 4), listOf(5, 6, 7, 8), listOf(9)), run(4) { write(1); write(byteArrayOf(2, 3), 0, 2); write(byteArrayOf(9, 4, 5, 6, 7, 8, 9), 1, 5); write(9) })
    }

    @Test fun `a write of exactly the chunk size is one chunk and nothing is left over`() {
        assertEquals(listOf(listOf(1, 2)), run(2) { write(byteArrayOf(1, 2)) })
        assertEquals(emptyList(), run(2) {})
    }
}

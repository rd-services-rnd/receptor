package app.receptor.androidkit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ImageBytesTest {
    @Test fun `uses the same size to check the limit and allocate the buffer`() {
        var reads = 0
        val buffer = assertNotNull(readImageBytes(
            readSize = { if (++reads == 1) 8L else 16L },
            readAt = { _, _ -> -1 },
        ))
        assertEquals(8, buffer.capacity())
        assertEquals(1, reads)
    }
}

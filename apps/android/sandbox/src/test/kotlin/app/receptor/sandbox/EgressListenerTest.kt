package app.receptor.sandbox

import java.io.Closeable
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EgressListenerTest {
    @Test fun `closes the descriptor owner after closing the listener wrapper`() {
        val closed = mutableListOf<String>()
        EgressListener(Closeable { closed += "wrapper" }, Closeable { closed += "owner" }).close()
        assertEquals(listOf("wrapper", "owner"), closed)
    }

    @Test fun `closes the descriptor owner when closing the wrapper fails`() {
        var closedOwner = false
        val listener = EgressListener(Closeable { throw IOException() }, Closeable { closedOwner = true })
        assertFailsWith<IOException> { listener.close() }
        assertEquals(true, closedOwner)
    }
}

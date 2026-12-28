package receptor.core.http

import kotlin.test.Test
import kotlin.test.assertEquals

class TailnetNameMemoryTest {
    private var stored: String? = null
    private val saves = mutableListOf<String>()

    private fun memory() = TailnetNameMemory({ stored }, { stored = it; saves += it })

    @Test fun `a name that resolved survives a failed lookup and a restart`() {
        assertEquals(null, memory().updateFromLookup { null })
        assertEquals("phone.tailnet-name.ts.net", memory().updateFromLookup { "phone.tailnet-name.ts.net" })
        val afterRestart = memory()
        assertEquals("phone.tailnet-name.ts.net", afterRestart.find())
        assertEquals("phone.tailnet-name.ts.net", afterRestart.updateFromLookup { null })
        assertEquals(listOf("phone.tailnet-name.ts.net"), saves)
    }

    @Test fun `a new name replaces the saved one and an unchanged name is not saved again`() {
        val memory = memory()
        memory.updateFromLookup { "phone.tailnet-name.ts.net" }
        memory.updateFromLookup { "phone.tailnet-name.ts.net" }
        assertEquals("pixel.tailnet-name.ts.net", memory.updateFromLookup { "pixel.tailnet-name.ts.net" })
        assertEquals(listOf("phone.tailnet-name.ts.net", "pixel.tailnet-name.ts.net"), saves)
    }
}

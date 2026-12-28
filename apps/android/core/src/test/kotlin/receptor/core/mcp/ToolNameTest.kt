package receptor.core.mcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ToolNameTest {
    @Test fun theToolListStaysExecAndView() {
        assertEquals(listOf("exec", "view"), ToolName.entries.map { it.key })
    }

    @Test fun everyToolIsFoundByItsKeyAndNothingElseIs() {
        ToolName.entries.forEach { assertEquals(it, ToolName.find(it.key)) }
        assertNull(ToolName.find("EXEC"))
        assertNull(ToolName.find("shell"))
    }
}

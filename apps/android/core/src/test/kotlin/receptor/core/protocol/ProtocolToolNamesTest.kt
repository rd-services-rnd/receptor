package receptor.core.protocol

import receptor.core.mcp.ToolName
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolToolNamesTest {
    @Test fun theToolListIsExactlyTheToolsInTheProtocolFile() {
        val pinned = ProtocolTools.list().map(ProtocolTools::getName)
        assertEquals(pinned, ToolName.entries.map { it.key })
    }
}

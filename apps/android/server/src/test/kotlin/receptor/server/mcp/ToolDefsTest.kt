package receptor.server.mcp

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.mcp.ToolDef
import receptor.core.wire.ExecMode
import kotlin.test.Test
import kotlin.test.assertContains

class ToolDefsTest {
    @Test fun descriptionsShowTheNumericDefaults() {
        assertContains(ToolDefs.buildExec(ExecMode.SHELL).descriptionOf("timeout_s"), "(default ${ReceptorTools.DEFAULT_TIMEOUT_S})")
        assertContains(ToolDefs.VIEW.descriptionOf("max_px"), "(default ${ReceptorTools.DEFAULT_MAX_PX})")
    }

    private fun ToolDef.descriptionOf(field: String) =
        inputSchema.getValue("properties").jsonObject.getValue(field).jsonObject.getValue("description").jsonPrimitive.content
}

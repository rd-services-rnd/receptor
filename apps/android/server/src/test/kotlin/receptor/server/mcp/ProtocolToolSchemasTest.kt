package receptor.server.mcp

import receptor.server.TemporaryHomes
import receptor.shell.FrontHomes

import receptor.core.testIds
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.mcp.Principal
import receptor.core.mcp.ToolDef
import receptor.core.protocol.ProtocolTools
import receptor.core.wire.ExecMode
import receptor.server.files.JvmImageCodec
import kotlin.test.Test
import kotlin.test.assertEquals

class ProtocolToolSchemasTest : TemporaryHomes() {
    private val home = createTestFolder("receptor-protocol")

    private fun listTools(callerMode: ExecMode) = ReceptorTools(
        ReceptorProcessRunner(), { _, _, _, _ -> }, RecordingCallGrants(), JvmImageCodec,
        frontHomes = FrontHomes(home), recordInputFailure = {}, ids = testIds(),
    ).tools(Principal("k", "c", "Claude", "g", callerMode))

    private fun toPinnedFacts(tool: ToolDef): JsonObject {
        val properties = tool.inputSchema.getValue("properties").jsonObject.mapValues { (_, property) -> JsonObject(property.jsonObject - "description") }
        val schema = JsonObject(tool.inputSchema + ("properties" to JsonObject(properties)))
        return JsonObject(tool.toJson() - "description" + ("inputSchema" to schema))
    }

    @Test fun eachCallersExecModeListsTheProtocolToolsWithTheirTitlesSchemasAndAnnotations() {
        ExecMode.entries.forEach { mode ->
            val pinned = ProtocolTools.list().map { ProtocolTools.buildForMode(it, mode) }
            assertEquals(pinned, listTools(mode).map(::toPinnedFacts), "tools listed for a ${mode.key} caller")
        }
    }
}

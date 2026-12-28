package receptor.core.mcp

import receptor.core.wire.ExecMode

@kotlinx.serialization.Serializable
data class Principal(
    val connectionId: String,
    val clientId: String,
    val clientName: String,
    val grant: String,
    val execMode: ExecMode,
)

package receptor.core.mcp

object Protocol {
    const val MODERN = "2026-07-28"
    val MODERN_VERSIONS = listOf(MODERN)
    val INITIALIZE_VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26")
    val SUPPORTED = MODERN_VERSIONS + INITIALIZE_VERSIONS

    const val META_VERSION = "io.modelcontextprotocol/protocolVersion"
    const val META_CLIENT_INFO = "io.modelcontextprotocol/clientInfo"
    const val META_SERVER_INFO = "io.modelcontextprotocol/serverInfo"

    const val PARSE_ERROR = -32700
    const val INVALID_REQUEST = -32600
    const val METHOD_NOT_FOUND = -32601
    const val INVALID_PARAMS = -32602
    const val HEADER_MISMATCH = -32020
    const val UNSUPPORTED_VERSION = -32022
}

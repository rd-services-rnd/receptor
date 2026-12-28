package receptor.core.http

private const val KIB = 1024L
private const val MIB = 1024L * KIB

enum class BodyLimit(val maxBytes: Long) {
    REGISTER(64 * KIB),
    TOKEN(64 * KIB),
    MCP(4 * MIB),
    CLIENT_METADATA(64 * KIB),
    NARROW(4 * KIB),
    GATEWAY_UPLOAD(4 * MIB),
}

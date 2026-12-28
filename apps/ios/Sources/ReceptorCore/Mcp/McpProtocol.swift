import Foundation

public enum McpProtocol {
    public static let modern = "2026-07-28"
    public static let modernVersions = [modern]
    public static let legacyVersions = ["2025-11-25", "2025-06-18", "2025-03-26"]
    public static let supported = modernVersions + legacyVersions

    public static let metaVersion = "io.modelcontextprotocol/protocolVersion"
    public static let metaClientInfo = "io.modelcontextprotocol/clientInfo"
    public static let metaServerInfo = "io.modelcontextprotocol/serverInfo"

    public static let parseError = -32700
    public static let invalidRequest = -32600
    public static let methodNotFound = -32601
    public static let invalidParams = -32602
    public static let headerMismatch = -32020
    public static let unsupportedVersion = -32022
}

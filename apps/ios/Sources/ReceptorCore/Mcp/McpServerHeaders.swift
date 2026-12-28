import Foundation

extension McpServer {
    private static let namedMethods: Set<String> = ["tools/call", "resources/read", "prompts/get"]

    public static func decodeHeaderValue(
        _ raw: String,
        recordInputFailure: (String) -> Void
    ) -> String? {
        if raw.hasPrefix("=?base64?") && raw.hasSuffix("?=") && raw.count >= 11 {
            let start = raw.index(raw.startIndex, offsetBy: 9)
            let end = raw.index(raw.endIndex, offsetBy: -2)
            let encoded = String(raw[start..<end])
            guard let data = Data(base64Encoded: encoded),
                  let decoded = String(data: data, encoding: .utf8)
            else {
                recordInputFailure("Invalid MCP header encoding")
                return nil
            }
            return decoded
        }
        let hasInvalidControl = raw.unicodeScalars.contains { scalar in
            (scalar.value < 0x20 && scalar.value != 0x09) || scalar.value > 0x7e
        }
        return hasInvalidControl ? nil : raw
    }

    func validateModernHeaders(
        id: JsonValue?,
        method: String,
        params: [String: JsonValue],
        headerVersion: String?,
        metaVersion: String?,
        header: (String) -> String?
    ) -> Parsed? {
        guard let headerVersion else {
            return mismatch(id: id, message: "Missing MCP-Protocol-Version header")
        }
        guard let metaVersion else {
            return mismatch(id: id, message: "Missing _meta.\(McpProtocol.metaVersion)")
        }
        if metaVersion != headerVersion {
            return mismatch(
                id: id,
                message: "MCP-Protocol-Version header '\(headerVersion)' does not match body '\(metaVersion)'"
            )
        }
        guard let headerMethod = header("Mcp-Method") else {
            return mismatch(id: id, message: "Missing Mcp-Method header")
        }
        if headerMethod != method {
            return mismatch(
                id: id,
                message: "Mcp-Method header '\(headerMethod)' does not match body '\(method)'"
            )
        }
        if Self.namedMethods.contains(method) {
            let bodyName = params["name"]?.primitiveContent ?? params["uri"]?.primitiveContent
            guard let raw = header("Mcp-Name") else {
                return mismatch(id: id, message: "Missing Mcp-Name header")
            }
            guard let headerName = Self.decodeHeaderValue(raw, recordInputFailure: recordInputFailure) else {
                return mismatch(id: id, message: "Mcp-Name header is not valid")
            }
            if headerName != bodyName {
                let shownBody = bodyName ?? "null"
                return mismatch(
                    id: id,
                    message: "Mcp-Name header '\(headerName)' does not match body '\(shownBody)'"
                )
            }
        }
        return nil
    }
}

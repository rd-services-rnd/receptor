import Foundation

public struct CallToolOperation: Sendable, Equatable {
    public let name: String
    public let arguments: [String: JsonValue]
    public let progressToken: JsonValue?
    public let clientName: Result<String?, ToolInputError>

    public init(
        name: String,
        arguments: [String: JsonValue],
        progressToken: JsonValue?,
        clientName: Result<String?, ToolInputError>
    ) {
        self.name = name
        self.arguments = arguments
        self.progressToken = progressToken
        self.clientName = clientName
    }
}

public enum RequestOperation: Sendable, Equatable {
    case initialize(version: String)
    case discover
    case ping
    case listTools
    case listResources
    case listPrompts
    case unknown
    case missingToolName
    case callTool(CallToolOperation)

    public static func parse(
        method: String,
        params: [String: JsonValue],
        recordInputFailure: (String) -> Void
    ) -> RequestOperation {
        switch method {
        case "initialize":
            let asked = params["protocolVersion"]?.primitiveContent
            let version = asked.flatMap { McpProtocol.legacyVersions.contains($0) ? $0 : nil }
                ?? McpProtocol.legacyVersions[0]
            return .initialize(version: version)
        case "server/discover":
            return .discover
        case "ping":
            return .ping
        case "tools/list":
            return .listTools
        case "resources/list":
            return .listResources
        case "prompts/list":
            return .listPrompts
        case "tools/call":
            guard let name = params["name"]?.primitiveContent else {
                return .missingToolName
            }
            let arguments = params["arguments"]?.objectValue ?? [:]
            let progressToken = params["_meta"]?.objectValue?["progressToken"]
            let clientName: Result<String?, ToolInputError>
            do {
                clientName = .success(try parseClientName(params))
            } catch let error as ToolInputError {
                recordInputFailure("Invalid MCP client metadata")
                clientName = .failure(error)
            } catch {
                recordInputFailure("Invalid MCP client metadata")
                clientName = .failure(ToolInputError("Invalid MCP client metadata"))
            }
            return .callTool(
                CallToolOperation(
                    name: name,
                    arguments: arguments,
                    progressToken: progressToken,
                    clientName: clientName
                )
            )
        default:
            return .unknown
        }
    }

    private static func parseClientName(_ params: [String: JsonValue]) throws -> String? {
        let metaClientInfo = params["_meta"]?.objectValue?[McpProtocol.metaClientInfo]?.objectValue
        if let name = try extractPrimitiveName(from: metaClientInfo) {
            return name
        }
        let clientInfo = params["clientInfo"]?.objectValue
        return try extractPrimitiveName(from: clientInfo)
    }

    private static func extractPrimitiveName(from container: [String: JsonValue]?) throws -> String? {
        guard let raw = container?["name"], raw != .null else {
            return nil
        }
        guard let content = raw.primitiveContent else {
            throw ToolInputError("Invalid MCP client metadata")
        }
        return content
    }
}

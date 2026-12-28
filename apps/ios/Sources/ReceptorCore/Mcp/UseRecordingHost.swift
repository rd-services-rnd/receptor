import ReceptorProtocol

public struct UseRecordingHost: ToolHost {
    private let host: any ToolHost
    private let isPaused: @Sendable (_ connectionId: String) -> Bool
    private let recordUse: @Sendable (_ connectionId: String) -> Void

    public init(
        host: any ToolHost,
        isPaused: @escaping @Sendable (_ connectionId: String) -> Bool,
        recordUse: @escaping @Sendable (_ connectionId: String) -> Void
    ) {
        self.host = host
        self.isPaused = isPaused
        self.recordUse = recordUse
    }

    public func tools(principal: Principal) -> [ToolDef] {
        host.tools(principal: principal)
    }

    public func call(name: String, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        if McpToolName.find(name) != nil, !isPaused(context.principal.connectionId) {
            recordUse(context.principal.connectionId)
        }
        return try await host.call(name: name, arguments: arguments, context: context)
    }
}

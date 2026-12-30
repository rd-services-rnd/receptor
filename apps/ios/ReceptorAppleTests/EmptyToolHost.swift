import ReceptorCore

struct EmptyToolHost: ToolHost {
    func tools(principal: Principal) -> [ToolDef] {
        []
    }

    func call(name: String, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        ToolResult(content: [])
    }
}

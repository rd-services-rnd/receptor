import ReceptorCore
import ReceptorProtocol

struct HealthSweepingHost: ToolHost {
    let host: any ToolHost
    let sweep: HealthFileSweep

    func tools(principal: Principal) -> [ToolDef] {
        host.tools(principal: principal)
    }

    func call(name: String, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        sweep.run()
        return try await host.call(name: name, arguments: arguments, context: context)
    }
}

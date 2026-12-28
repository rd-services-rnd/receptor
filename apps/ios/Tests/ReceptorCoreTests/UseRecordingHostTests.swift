import ReceptorProtocol
import Synchronization
import Testing
@testable import ReceptorCore

private struct AnsweringHost: ToolHost {
    func tools(principal: Principal) -> [ToolDef] {
        []
    }

    func call(name: String, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        ToolResult.text(name)
    }
}

private final class UseLog: Sendable {
    private let ids = Mutex<[String]>([])

    func add(_ id: String) {
        ids.withLock { $0.append(id) }
    }

    func list() -> [String] {
        ids.withLock { $0 }
    }
}

struct UseRecordingHostTests {
    private func listUses(tool: String, isPaused: Bool) async throws -> [String] {
        let log = UseLog()
        let host = UseRecordingHost(host: AnsweringHost(), isPaused: { _ in isPaused }, recordUse: { log.add($0) })
        let principal = Principal(connectionId: "c1", clientId: "app", clientName: "Claude", grant: "g1", execMode: .receptor)
        let context = ToolContext(principal: principal, clientName: nil, progress: { _ in })
        let result = try await host.call(name: tool, arguments: [:], context: context)
        #expect(result == ToolResult.text(tool))
        return log.list()
    }

    @Test(arguments: ["exec", "view"])
    func aCallCountsAsUse(tool: String) async throws {
        #expect(try await listUses(tool: tool, isPaused: false) == ["c1"])
    }

    @Test func aPausedAgentsCallAndAnUnknownToolDoNotCount() async throws {
        #expect(try await listUses(tool: "exec", isPaused: true).isEmpty)
        #expect(try await listUses(tool: "delete", isPaused: false).isEmpty)
    }
}

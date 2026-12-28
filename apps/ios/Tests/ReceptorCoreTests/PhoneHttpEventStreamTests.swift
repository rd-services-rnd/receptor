import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("MCP event streams") struct PhoneHttpEventStreamTests {
    private static let callBody: [String: JsonValue] = [
        "jsonrpc": .string("2.0"),
        "id": .int(9),
        "method": .string("tools/call"),
        "params": .object([
            "name": .string("exec"),
            "arguments": .object(["cmd": .string("receptor status")]),
            "_meta": .object(["progressToken": .string("p1")]),
        ]),
    ]

    private static func buildHeaders(token: String, accept: String) -> [String: String] {
        ["Authorization": "Bearer \(token)", "Content-Type": "application/json", "Accept": accept]
    }

    private static func toText(_ json: [String: JsonValue]) throws -> String {
        String(decoding: try JsonValue.object(json).toJsonData(), as: UTF8.self)
    }

    private static func listMessages(_ body: String) throws -> [[String: JsonValue]] {
        try body.components(separatedBy: "\n\n").filter { !$0.isEmpty }.map { message in
            let lines = message.components(separatedBy: "\n")
            #expect(lines.first == "event: message")
            let data = try #require(lines.last?.dropFirst("data: ".count))
            return try #require(try JsonValue.parseData(Data(data.utf8)).objectValue)
        }
    }

    @Test("A tool call that accepts an event stream gets its progress and result as events")
    func localStream() async throws {
        let harness = PhoneHttpHarness()
        let token = try await harness.signIn()
        let response = try await harness.send(
            "POST", "/mcp",
            headers: Self.buildHeaders(token: token, accept: "application/json, text/event-stream"),
            body: try Self.toText(Self.callBody)
        )
        #expect(response.status == 200)
        #expect(response.findHeader("Content-Type") == "text/event-stream")
        #expect(response.findHeader("Cache-Control") == "no-cache")
        let messages = try Self.listMessages(response.toBodyText())
        #expect(messages.count == 2)
        #expect(messages.first?["method"] == .string("notifications/progress"))
        #expect(messages.first?["params"]?.objectValue?["message"] == .string(PhoneHttpHarness.progressMessage))
        #expect(messages.last?["id"] == .int(9))
        #expect(messages.last?["result"]?.objectValue?["structuredContent"]?.objectValue?["exit_code"] == .int(0))
    }

    @Test("Without an event-stream Accept, or for a request that doesn't stream, the answer is JSON")
    func localJson() async throws {
        let harness = PhoneHttpHarness()
        let token = try await harness.signIn()
        let plain = try await harness.send(
            "POST", "/mcp", headers: Self.buildHeaders(token: token, accept: "application/json"),
            body: try Self.toText(Self.callBody)
        )
        #expect(plain.findHeader("Content-Type") == "application/json")
        #expect(try plain.parseJsonBody()["id"] == .int(9))
        let listed = try await harness.send(
            "POST", "/mcp", headers: Self.buildHeaders(token: token, accept: "text/event-stream"),
            body: try Self.toText(["jsonrpc": .string("2.0"), "id": .int(1), "method": .string("tools/list")])
        )
        #expect(listed.findHeader("Content-Type") == "application/json")
    }

    @Test("Over the gateway a streamed tool call is sent as event-stream frames")
    func gatewayStream() async throws {
        let harness = PhoneHttpHarness()
        let token = try await harness.signIn()
        let reply = try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(),
            method: "POST",
            path: "/mcp",
            headers: Self.buildHeaders(token: token, accept: "text/event-stream")
                .reduce(into: [:]) { $0[$1.key.lowercased()] = $1.value },
            body: try Self.toText(Self.callBody)
        )
        #expect(reply.status == 200)
        #expect(reply.headers == [
            "content-type": .string("text/event-stream"), "cache-control": .string("no-cache"),
        ])
        let messages = try Self.listMessages(reply.body)
        #expect(messages.map { $0["method"]?.stringValue ?? "result" } == ["notifications/progress", "result"])
    }
}

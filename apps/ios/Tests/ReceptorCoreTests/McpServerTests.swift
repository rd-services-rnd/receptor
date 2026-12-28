import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

private final class EchoToolHost: ToolHost, @unchecked Sendable {
    func tools(principal: Principal) -> [ToolDef] {
        [
            ToolDef(name: "exec", title: "Run", description: "Runs things", inputSchema: ["type": .string("object")]),
            ToolDef(name: "view", title: "View", description: "Views things", inputSchema: ["type": .string("object")]),
        ]
    }

    func call(name: String, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        await context.progress("working")
        let cmd = arguments["cmd"]?.stringValue ?? "nil"
        return ToolResult.text("\(name):\(cmd)")
    }
}

private final class FailureLog: @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [String] = []

    func record(_ message: String) {
        lock.withLock { entries.append(message) }
    }

    func list() -> [String] {
        lock.withLock { entries }
    }
}

private final class NotificationBox: @unchecked Sendable {
    private let lock = NSLock()
    private var items: [[String: JsonValue]] = []

    func append(_ item: [String: JsonValue]) {
        lock.withLock { items.append(item) }
    }

    func list() -> [[String: JsonValue]] {
        lock.withLock { items }
    }
}

@Suite struct McpServerTests {
    private let principal = Principal(
        connectionId: "k1",
        clientId: "c1",
        clientName: "Test",
        grant: "g",
        execMode: .receptor
    )

    private func makeServer(failures: FailureLog = FailureLog()) -> McpServer {
        McpServer(
            host: EchoToolHost(),
            serverName: "receptor",
            serverVersion: "0.1",
            instructions: "Use exec.",
            recordInputFailure: { failures.record($0) }
        )
    }

    private func modernBody(_ method: String, params: String = "", id: Int = 1) -> String {
        let prefix = params.isEmpty ? "" : "\(params),"
        return """
        {"jsonrpc":"2.0","id":\(id),"method":"\(method)","params":{\(prefix)"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28","io.modelcontextprotocol/clientInfo":{"name":"T","version":"1"}}}}
        """
    }

    private func makeHeaders(_ pairs: (String, String)...) -> (String) -> String? {
        let map = Dictionary(uniqueKeysWithValues: pairs.map { ($0.0.lowercased(), $0.1) })
        return { map[$0.lowercased()] }
    }

    @Test func discoverAndListEndpointsWork() async throws {
        let server = makeServer()
        guard case .ok(let discoverReq) = server.parse(
            body: modernBody("server/discover"),
            header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", "server/discover"))
        ) else {
            Issue.record("Expected discover parse ok")
            return
        }
        let discoverReply = try await server.execute(discoverReq, principal: principal)
        #expect(discoverReply.status == 200)
        let discoverResult = try #require(discoverReply.body?["result"]?.objectValue)
        #expect(discoverResult["resultType"]?.stringValue == "complete")
        #expect(discoverResult["supportedVersions"]?.arrayValue?.contains(.string("2026-07-28")) == true)
        #expect(
            discoverResult["_meta"]?.objectValue?["io.modelcontextprotocol/serverInfo"]?.objectValue?["name"]?.stringValue
                == "receptor"
        )

        guard case .ok(let listReq) = server.parse(
            body: modernBody("tools/list"),
            header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", "tools/list"))
        ) else {
            Issue.record("Expected tools/list parse ok")
            return
        }
        #expect(!server.streams(listReq))
        let listResult = try #require(try await server.execute(listReq, principal: principal).body?["result"]?.objectValue)
        #expect(listResult["tools"]?.arrayValue?.compactMap { $0["name"]?.stringValue } == ["exec", "view"])
        #expect(listResult["cacheScope"]?.stringValue == "private")
        #expect(listResult["ttlMs"]?.int64Value == 3_600_000)

        for method in ["resources/list", "prompts/list"] {
            guard case .ok(let req) = server.parse(
                body: modernBody(method),
                header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", method))
            ) else {
                Issue.record("Expected \(method) parse ok")
                return
            }
            let result = try #require(try await server.execute(req, principal: principal).body?["result"]?.objectValue)
            #expect(result["cacheScope"]?.stringValue == "private")
        }
    }

    @Test func headerMismatchAndBase64Decoding() {
        let failures = FailureLog()
        let server = makeServer(failures: failures)
        let body = modernBody("tools/call", params: "\"name\":\"exec\",\"arguments\":{\"cmd\":\"ls\"}")

        guard case .fail(let missingReply) = server.parse(
            body: body,
            header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", "tools/call"))
        ) else {
            Issue.record("Expected missing header failure")
            return
        }
        #expect(missingReply.status == 400)
        #expect(missingReply.body?["error"]?.objectValue?["code"]?.intValue == -32020)

        guard case .fail = server.parse(
            body: body,
            header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", "tools/call"), ("Mcp-Name", "view"))
        ) else {
            Issue.record("Expected wrong name failure")
            return
        }
        guard case .ok(let legacyReq) = server.parse(
            body: body,
            header: makeHeaders(("MCP-Protocol-Version", "2025-11-25"), ("Mcp-Method", "tools/call"), ("Mcp-Name", "exec"))
        ) else {
            Issue.record("Expected legacy header override ok")
            return
        }
        #expect(!legacyReq.isModern)

        guard case .fail = server.parse(
            body: body.replacingOccurrences(of: "2026-07-28", with: "2099-01-01"),
            header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", "tools/call"), ("Mcp-Name", "exec"))
        ) else {
            Issue.record("Expected version mismatch failure")
            return
        }

        #expect(McpServer.decodeHeaderValue("=?base64?ZXhlYw==?=", recordInputFailure: { failures.record($0) }) == "exec")
        #expect(McpServer.decodeHeaderValue("bad\nvalue", recordInputFailure: { failures.record($0) }) == nil)
        #expect(McpServer.decodeHeaderValue("=?base64?!!!?=", recordInputFailure: { failures.record($0) }) == nil)
        #expect(failures.list() == ["Invalid MCP header encoding"])
    }

    @Test func unsupportedVersionAndToolCallWithProgress() async throws {
        let server = makeServer()
        guard case .fail(let versionReply) = server.parse(
            body: modernBody("tools/list").replacingOccurrences(of: "2026-07-28", with: "1900-01-01"),
            header: makeHeaders(("MCP-Protocol-Version", "1900-01-01"), ("Mcp-Method", "tools/list"))
        ) else {
            Issue.record("Expected unsupported version failure")
            return
        }
        #expect(versionReply.status == 400)
        #expect(versionReply.body?["error"]?.objectValue?["code"]?.intValue == -32022)
        #expect(versionReply.body?["error"]?.objectValue?["data"]?.objectValue?["requested"]?.stringValue == "1900-01-01")

        let callBody = """
        {"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"exec","arguments":{"cmd":"ls"},"_meta":{"progressToken":"p1","io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}
        """
        guard case .ok(let req) = server.parse(
            body: callBody,
            header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", "tools/call"), ("Mcp-Name", "exec"))
        ) else {
            Issue.record("Expected Parsed.ok")
            return
        }
        #expect(server.streams(req))
        let notes = NotificationBox()
        let reply = try await server.execute(req, principal: principal) { notes.append($0) }
        #expect(reply.body?["result"]?.objectValue?["content"]?.arrayValue?.first?["text"]?.stringValue == "exec:ls")
        let sent = notes.list()
        #expect(sent.count == 1)
        #expect(sent[0]["method"]?.stringValue == "notifications/progress")
        #expect(sent[0]["params"]?.objectValue?["progress"]?.intValue == 1)
    }

    @Test func legacyFlowAndErrorReplies() async throws {
        let failures = FailureLog()
        let server = makeServer(failures: failures)
        let initBody = """
        {"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"claude-ai","version":"1"}}}
        """
        guard case .ok(let initReq) = server.parse(body: initBody, header: makeHeaders()) else {
            Issue.record("Expected initialize ok")
            return
        }
        let initReply = try await server.execute(initReq, principal: principal)
        #expect(initReply.body?["result"]?.objectValue?["protocolVersion"]?.stringValue == "2025-06-18")
        #expect(initReply.body?["result"]?.objectValue?["resultType"] == nil)

        guard case .ok(let noteReq) = server.parse(
            body: "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",
            header: makeHeaders(("MCP-Protocol-Version", "2025-06-18"))
        ) else {
            Issue.record("Expected notification ok")
            return
        }
        #expect(try await server.execute(noteReq, principal: principal).status == 202)

        guard case .ok(let pingReq) = server.parse(
            body: "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"ping\"}",
            header: makeHeaders(("MCP-Protocol-Version", "2025-06-18"))
        ) else {
            Issue.record("Expected legacy ping ok")
            return
        }
        #expect(try await server.execute(pingReq, principal: principal).status == 200)

        guard case .ok(let modernPingReq) = server.parse(
            body: modernBody("ping"),
            header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", "ping"))
        ) else {
            Issue.record("Expected modern ping parse ok")
            return
        }
        #expect(try await server.execute(modernPingReq, principal: principal).status == 404)

        guard case .ok(let unknownToolReq) = server.parse(
            body: modernBody("tools/call", params: "\"name\":\"nope\",\"arguments\":{}"),
            header: makeHeaders(("MCP-Protocol-Version", "2026-07-28"), ("Mcp-Method", "tools/call"), ("Mcp-Name", "nope"))
        ) else {
            Issue.record("Expected unknown tool parse ok")
            return
        }
        #expect(try await server.execute(unknownToolReq, principal: principal).body?["error"]?.objectValue?["code"]?.intValue == -32602)

        guard case .ok(let badMetaReq) = server.parse(
            body: "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"view\",\"clientInfo\":{\"name\":{}}}}",
            header: makeHeaders(("MCP-Protocol-Version", "2025-06-18"))
        ) else {
            Issue.record("Expected bad clientInfo parse ok")
            return
        }
        #expect(try await server.execute(badMetaReq, principal: principal).body?["error"]?.objectValue?["code"]?.intValue == -32602)

        guard case .fail(let batchReply) = server.parse(body: "[]", header: makeHeaders()),
              case .fail(let parseReply) = server.parse(body: "{nope", header: makeHeaders()) else {
            Issue.record("Expected batch and parse failures")
            return
        }
        #expect(batchReply.body?["error"]?.objectValue?["code"]?.intValue == -32600)
        #expect(parseReply.body?["error"]?.objectValue?["code"]?.intValue == -32700)
        #expect(failures.list().contains("Invalid MCP JSON"))
        #expect(failures.list().contains("Invalid MCP client metadata"))
        #expect(failures.list().contains("Invalid MCP tool input"))
    }
}

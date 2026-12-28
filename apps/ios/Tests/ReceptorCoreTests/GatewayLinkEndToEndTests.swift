#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private final class TestToolHost: ToolHost, @unchecked Sendable {
    func tools(principal: Principal) -> [ToolDef] {
        [
            ToolDef(name: "exec", title: "Run", description: "Runs commands", inputSchema: ["type": .string("object")]),
            ToolDef(name: "view", title: "View", description: "Views files", inputSchema: ["type": .string("object")]),
        ]
    }

    func call(name: String, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        await context.progress("running")
        let cmd = arguments["cmd"]?.stringValue ?? ""
        return ToolResult.text("\(name):\(cmd)")
    }
}

private final class FixedClock: Clock, @unchecked Sendable {
    func nowMs() -> Int64 { 1_000_000 }
}

private final class PendingBox: @unchecked Sendable {
    private let lock = NSLock()
    private var items: [PendingAuthorization] = []

    func add(_ item: PendingAuthorization) {
        lock.withLock { items.append(item) }
    }

    func last() -> PendingAuthorization? {
        lock.withLock { items.last }
    }
}

private final class EndToEndHandler: GatewayRequestHandler, @unchecked Sendable {
    private let mcp: McpServer
    private let auth: AuthServer
    private let base: String

    init(mcp: McpServer, auth: AuthServer, base: String) {
        self.mcp = mcp
        self.auth = auth
        self.base = base
    }

    func handle(request: GatewayInput.Request, phone: EnrolledPhone, exchange: GatewayExchange) async throws {
        guard let route = GatewayPath.find(method: request.method, path: request.path) else {
            try await exchange.respond(.text(status: 404, contentType: "text/plain", body: GatewayHttpReplyConstants.notFoundText))
            return
        }
        switch route {
        case .mcp:
            try await answerMcp(exchange)
        case .authorize:
            let reply = await auth.authorize(params: exchange.queryParameters(), clientMetadata: nil, issuer: base, resource: "\(base)/mcp", source: .gateway)
            try await respondAuth(reply, exchange: exchange)
        case .authorizeWait:
            guard let id = exchange.queryParameters()["id"] else {
                try await exchange.respond(.text(status: 400, contentType: "text/html", body: AuthServer.incompleteLink))
                return
            }
            let reply = await auth.poll(pendingId: id)
            try await respondAuth(reply, exchange: exchange)
        case .token:
            let body = exchange.receiveBody(limit: .token)
            guard case .text(let formText) = body else {
                try await exchange.respond(.tooLarge)
                return
            }
            let reply = await auth.token(form: parseForm(formText), basic: nil, resource: "\(base)/mcp")
            try await exchange.respond(.json(status: reply.status, body: reply.body, headers: ["cache-control": "no-store"]))
        case .health:
            try await exchange.respond(.json(status: 200, body: ["ok": .bool(true)]))
        case .activity, .narrow:
            try await exchange.respond(.empty(status: 204))
        }
    }

    private func answerMcp(_ exchange: GatewayExchange) async throws {
        let header = exchange.findHeader("authorization")
        let token = header?.hasPrefix("Bearer ") == true ? String(header!.dropFirst(7)).trimmingCharacters(in: .whitespaces) : nil
        let principal = await token.asyncMap { await auth.check(accessToken: $0, resource: "\(base)/mcp") }
        guard let principal else {
            let challenge = "Bearer resource_metadata=\"\(base)/.well-known/oauth-protected-resource/mcp\"" + (token != nil ? ", error=\"invalid_token\"" : "")
            try await exchange.respond(.json(status: 401, body: ["error": .string(token == nil ? "unauthorized" : "invalid_token")], headers: ["www-authenticate": challenge]))
            return
        }
        guard case .text(let body) = exchange.receiveBody(limit: .mcp) else {
            try await exchange.respond(.tooLarge)
            return
        }
        let parsed = mcp.parse(body: body, header: { exchange.findHeader($0) })
        switch parsed {
        case .fail(let reply):
            try await exchange.respond(toHttpReply(reply))
        case .ok(let req):
            if mcp.streams(req) && (exchange.findHeader("accept") ?? "").contains("text/event-stream") {
                try await exchange.respondEventStream { emit in
                    let reply = try await mcp.execute(req, principal: principal) { note in
                        try? await emit(note)
                    }
                    if let body = reply.body {
                        try await emit(body)
                    }
                }
            } else {
                try await exchange.respond(toHttpReply(try await mcp.execute(req, principal: principal, notify: nil)))
            }
        }
    }

    private func respondAuth(_ reply: AuthorizeReply, exchange: GatewayExchange) async throws {
        switch reply.kind {
        case "redirect":
            try await exchange.respond(.redirect(location: reply.redirect ?? ""))
        case "pending":
            try await exchange.respond(.text(status: 200, contentType: "text/html", body: "Approve on your phone"))
        default:
            try await exchange.respond(.text(status: 400, contentType: "text/html", body: reply.message ?? ""))
        }
    }

    private func toHttpReply(_ reply: McpReply) -> GatewayHttpReply {
        if let body = reply.body {
            return .json(status: reply.status, body: body)
        }
        return .empty(status: reply.status)
    }

    private func parseForm(_ text: String) -> [String: String] {
        var result: [String: String] = [:]
        for pair in text.split(separator: "&", omittingEmptySubsequences: true) {
            let parts = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            let name = GatewayInput.decodePercent(String(parts[0]), plusAsSpace: true) ?? ""
            let value = parts.count == 2 ? (GatewayInput.decodePercent(String(parts[1]), plusAsSpace: true) ?? "") : ""
            result[name] = value
        }
        return result
    }
}

private extension Optional {
    func asyncMap<T>(_ transform: (Wrapped) async -> T?) async -> T? {
        guard let value = self else { return nil }
        return await transform(value)
    }
}

private actor ReplyBox {
    private var frames: [GatewayFrame] = []
    private var waiters: [(id: String, continuation: CheckedContinuation<[String: JsonValue]?, Never>)] = []

    func append(_ frame: GatewayFrame) {
        frames.append(frame)
        drain()
    }

    func collectReply(id: String) async throws -> (status: Int, headers: [String: String], chunks: [String]) {
        var status = 0
        var headers: [String: String] = [:]
        var chunks: [String] = []
        while let obj = await nextFrame(for: id) {
            let kind = obj["t"]?.stringValue
            if kind == "head" {
                status = obj["status"]?.intValue ?? 0
                if let rawHeaders = obj["headers"]?.objectValue {
                    for (k, v) in rawHeaders {
                        headers[k] = v.stringValue ?? ""
                    }
                }
            } else if kind == "chunk" {
                chunks.append(obj["data"]?.stringValue ?? "")
            } else if kind == "end" {
                break
            }
        }
        return (status, headers, chunks)
    }

    private func nextFrame(for id: String) async -> [String: JsonValue]? {
        if let index = findFrameIndex(id: id) {
            let frame = frames.remove(at: index)
            return decodeFrame(frame)
        }
        return await withCheckedContinuation { continuation in
            waiters.append((id, continuation))
        }
    }

    private func drain() {
        var remaining: [(id: String, continuation: CheckedContinuation<[String: JsonValue]?, Never>)] = []
        for waiter in waiters {
            if let index = findFrameIndex(id: waiter.id) {
                let frame = frames.remove(at: index)
                waiter.continuation.resume(returning: decodeFrame(frame))
            } else {
                remaining.append(waiter)
            }
        }
        waiters = remaining
    }

    private func findFrameIndex(id: String) -> Int? {
        frames.firstIndex { frame in
            guard case .text(let text) = frame,
                  let obj = try? JsonValue.parseData(Data(text.utf8)).objectValue else {
                return false
            }
            return obj["id"]?.stringValue == id
        }
    }

    private func decodeFrame(_ frame: GatewayFrame) -> [String: JsonValue]? {
        guard case .text(let text) = frame else { return nil }
        return try? JsonValue.parseData(Data(text.utf8)).objectValue
    }
}

@Suite("GatewayLink end-to-end with McpServer and AuthServer")
struct GatewayLinkEndToEndTests {
    private let base = "https://phone.example.test"
    private let phone = EnrolledPhone.parse(id: "0123456789ab", recordFailure: { _ in })

    private func reqId(_ n: Int) -> String {
        let raw = String(n)
        return String(repeating: "0", count: 32 - raw.count) + raw
    }

    @Test("Full OAuth sign-in, MCP JSON and SSE calls, and 404 route through GatewayLink")
    func fullOAuthAndMcpFlow() async throws {
        let clock = FixedClock()
        let store = InMemoryOAuthStore()
        let pairing = PairingWindow(clock: clock)
        pairing.hold()
        let pendingBox = PendingBox()
        let auth = AuthServer(
            store: store,
            clock: clock,
            onPending: { pendingBox.add($0) },
            ids: SystemIds.shared,
            recordInputFailure: { _ in },
            pairing: pairing
        )
        let mcp = McpServer(
            host: TestToolHost(),
            serverName: "receptor",
            serverVersion: "0.1",
            instructions: "Use exec.",
            recordInputFailure: { _ in }
        )
        let handler = EndToEndHandler(mcp: mcp, auth: auth, base: base)
        let link = GatewayLink(handler: handler, reportUsageLimit: { _ in }, recordFailure: { _ in })
        let replies = ReplyBox()
        let send: @Sendable (GatewayFrame) async throws -> Void = { await replies.append($0) }

        await link.start(GatewayInput.Request(id: reqId(1), method: "POST", path: "/mcp", query: [:], headers: [:], body: .text("{}")), phone: phone, send: send)
        let unauth = try await replies.collectReply(id: reqId(1))
        #expect(unauth.status == 401)
        #expect(unauth.headers["www-authenticate"]?.contains("\(base)/.well-known/oauth-protected-resource/mcp") == true)

        let reg = await auth.register(metadata: [
            "client_name": .string("Claude"),
            "redirect_uris": .array([.string("http://localhost:5555/cb")]),
        ])
        let clientId = try #require(reg.body["client_id"]?.stringValue)
        let verifier = String(repeating: "v", count: 64)
        let challenge = P256Primitives.encodeBase64Url(Data(SHA256.hash(data: Data(verifier.utf8))))
        let authQuery: [String: String] = [
            "response_type": "code",
            "client_id": clientId,
            "redirect_uri": "http://localhost:5555/cb",
            "code_challenge": challenge,
            "code_challenge_method": "S256",
            "state": "s1",
            "resource": "\(base)/mcp",
        ]
        await link.start(GatewayInput.Request(id: reqId(2), method: "GET", path: "/authorize", query: authQuery, headers: [:], body: .text("")), phone: phone, send: send)
        let authPage = try await replies.collectReply(id: reqId(2))
        #expect(authPage.status == 200)
        #expect(authPage.chunks.joined().contains("Approve on your phone"))

        let pendingId = try #require(pendingBox.last()?.id)
        _ = auth.decide(pendingId: pendingId, approve: true)
        await link.start(GatewayInput.Request(id: reqId(3), method: "GET", path: "/authorize/wait", query: ["id": pendingId], headers: [:], body: .text("")), phone: phone, send: send)
        let waitReply = try await replies.collectReply(id: reqId(3))
        #expect(waitReply.status == 302)
        let location = try #require(waitReply.headers["location"])
        let codePart = try #require(location.split(separator: "?").last?.split(separator: "&").first { $0.hasPrefix("code=") })
        let code = String(codePart.dropFirst("code=".count))

        let tokenBody = "grant_type=authorization_code&code=\(code)&client_id=\(clientId)&redirect_uri=http%3A%2F%2Flocalhost%3A5555%2Fcb&code_verifier=\(verifier)"
        await link.start(GatewayInput.Request(id: reqId(4), method: "POST", path: "/token", query: [:], headers: ["content-type": "application/x-www-form-urlencoded"], body: .text(tokenBody)), phone: phone, send: send)
        let tokenReply = try await replies.collectReply(id: reqId(4))
        #expect(tokenReply.status == 200)
        #expect(tokenReply.headers["cache-control"] == "no-store")
        let tokenJson = try JsonValue.parseData(Data(tokenReply.chunks.joined().utf8)).objectValue
        let accessToken = try #require(tokenJson?["access_token"]?.stringValue)

        let callRpc = """
        {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"exec","arguments":{"cmd":"echo hi"},"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28","io.modelcontextprotocol/clientInfo":{"name":"T","version":"1"}}}}
        """
        let mcpHeaders = [
            "authorization": "Bearer \(accessToken)",
            "mcp-protocol-version": "2026-07-28",
            "mcp-method": "tools/call",
            "mcp-name": "exec",
            "accept": "application/json, text/event-stream",
            "content-type": "application/json",
        ]
        await link.start(GatewayInput.Request(id: reqId(5), method: "POST", path: "/mcp", query: [:], headers: mcpHeaders, body: .text(callRpc)), phone: phone, send: send)
        let sseReply = try await replies.collectReply(id: reqId(5))
        #expect(sseReply.status == 200)
        #expect(sseReply.headers["content-type"] == "text/event-stream")
        #expect(sseReply.chunks.allSatisfy { $0.hasPrefix("event: message\ndata: ") && $0.hasSuffix("\n\n") })
        #expect(sseReply.chunks.joined().contains("exec:echo hi"))

        await link.start(GatewayInput.Request(id: reqId(6), method: "GET", path: "/mcp", query: [:], headers: [:], body: .text("")), phone: phone, send: send)
        #expect(try await replies.collectReply(id: reqId(6)).status == 404)
    }
}
